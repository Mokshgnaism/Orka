package com.Orka.service;

import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.condition.Condition;
import com.Orka.ENUM.status.StateRunStatus;
import com.Orka.ENUM.status.TaskRunStatus;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.entities.condition.EvaluationContext;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.publisher.StateRunEventPublisher;
import com.Orka.repository.WorkflowRunRepository;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;
import java.util.stream.Collectors;
@Service
@Slf4j
@Transactional
public class WorkflowRunEngine {
    private final WorkflowRunRepository workflowRunRepository;
    private final TaskRunEngine taskRunEngine;
    private final StateRunEngine stateRunEngine;
    private final StateRunEventPublisher eventPublisher;

    public WorkflowRunEngine(WorkflowRunRepository workflowRunRepository, TaskRunEngine taskRunEngine, StateRunEngine stateRunEngine, StateRunEventPublisher eventPublisher) {
        this.workflowRunRepository = workflowRunRepository;
        this.taskRunEngine = taskRunEngine;
        this.stateRunEngine = stateRunEngine;
        this.eventPublisher = eventPublisher;
    }

//    State machine follows a same strategy to even update and start as well
//    it right now checks the whole workflow and the whole state runs to see for the next state (
//    TODO : don't use this for advancing workflow BUILD A dependency graph and reverse index that to efficiently traverse the event (in future)
    public WorkflowRun advanceWorkflow(UUID workflowRunId,boolean justStarted){
        log.info("Workflow run advancement started for {}", workflowRunId);
        WorkflowRun workflowRun = workflowRunRepository.findByIdForUpdate(workflowRunId).orElse(null);
        if(workflowRun == null){
            log.error("Workflow run advancement failed for {} (workflow not found[BUG])", workflowRunId);
            return null;
        }
        WorkflowRunStatus status = workflowRun.getStatus();
        if(status == WorkflowRunStatus.COMPLETED || status == WorkflowRunStatus.FAILED || status == WorkflowRunStatus.CANCELLED){
            log.info("Workflow run {} is already {}", workflowRunId, status);
            return workflowRun;
        }
        // Kafka may deliver the created event twice; starting again would reset a run in progress.
        if(justStarted && status == WorkflowRunStatus.CREATED)
            taskRunEngine.setStart(workflowRun);
        if(workflowRun.getStartedAt() == null)
            workflowRun.setStartedAt(Instant.now());

        advanceTasks(workflowRun);

        EvaluationContext evaluationContext = new EvaluationContext(workflowRun,workflowRun.getWorkflowDefinition());
        // Definitions created before these conditions existed have none.
        if(isSatisfied(workflowRun.getWorkflowDefinition().getCompletedCondition(), evaluationContext)){
            finish(workflowRun, WorkflowRunStatus.COMPLETED, null);
        }else if(isSatisfied(workflowRun.getWorkflowDefinition().getFailedCondition(), evaluationContext)){
            finish(workflowRun, WorkflowRunStatus.FAILED, null);
        }else if(isStuck(workflowRun)){
            finishStuck(workflowRun);
        }else {
            workflowRun.setStatus(WorkflowRunStatus.RUNNING);
        }
        return workflowRunRepository.save(workflowRun);
    }

    /** A state's script finished; its output is already stored on the state run. */
    public void scriptCompleted(UUID workflowRunId, UUID stateRunId, boolean failed){
        workflowRunRepository.findByIdForUpdate(workflowRunId).ifPresent(workflowRun ->
                workflowRun.getTaskRuns().stream()
                        .flatMap(taskRun -> taskRun.getStateRuns().stream())
                        .filter(stateRun -> stateRunId.equals(stateRun.getId()))
                        .findFirst()
                        .ifPresent(stateRun -> {
                            stateRun.setAnsweredAt(Instant.now());
                            if(failed)
                                taskRunEngine.markScriptFailed(stateRun);
                        }));
        advanceWorkflow(workflowRunId, false);
    }

    /**
     * One task's move can satisfy a condition of a task that was already checked, and no further event
     * would arrive for it. So repeat until nothing moves; the cap stops definitions that cycle.
     */
    private void advanceTasks(WorkflowRun workflowRun){
        int maxPasses = 1 + workflowRun.getTaskRuns().stream().mapToInt(taskRun -> taskRun.getStateRuns().size()).sum();
        for(int pass = 0; pass < maxPasses; pass++){
            workflowRun.getTaskRuns().stream()
                    .flatMap(taskRun -> taskRun.getStateRuns().stream())
                    .forEach(stateRunEngine::updateInput);
            boolean moved = false;
            for(TaskRun taskRun : workflowRun.getTaskRuns()){
                moved |= taskRunEngine.update(taskRun);
            }
            if(!moved)
                return;
        }
        log.warn("Workflow run {} still changing after {} passes; its conditions probably form a cycle", workflowRun.getId(), maxPasses);
    }

    private void finish(WorkflowRun workflowRun, WorkflowRunStatus status, String reason){
        workflowRun.setStatus(status);
        workflowRun.setStatusReason(reason);
        workflowRun.setCompletedAt(Instant.now());
        eventPublisher.publishWorkflowFinished(workflowRun.getId());
    }

    /**
     * Tasks only move when an answer or a script result arrives. When none is awaited, no event will ever
     * come again and the run would stay RUNNING forever.
     */
    private static boolean isStuck(WorkflowRun workflowRun){
        return workflowRun.getTaskRuns().stream()
                .map(TaskRun::getCurrentStateRun)
                .noneMatch(current -> current != null && TaskRunEngine.isPending(current));
    }

    private void finishStuck(WorkflowRun workflowRun){
        Condition completed = workflowRun.getWorkflowDefinition().getCompletedCondition();
        boolean noCompletedCondition = completed == null || completed.getExpression() == null || completed.getExpression().isBlank();
        boolean allDone = workflowRun.getTaskRuns().stream().allMatch(taskRun -> taskRun.getStatus() == TaskRunStatus.COMPLETED);
        if(noCompletedCondition && allDone){
            finish(workflowRun, WorkflowRunStatus.COMPLETED, null);
            return;
        }
        String reason = stuckReason(workflowRun);
        log.warn("Workflow run {} stopped: {}", workflowRun.getId(), reason);
        finish(workflowRun, WorkflowRunStatus.FAILED, reason);
    }

    /** Shown to people as it is. */
    private static String stuckReason(WorkflowRun workflowRun){
        String halted = workflowRun.getTaskRuns().stream()
                .filter(taskRun -> taskRun.getCurrentStateRun() != null
                        && !TaskRunEngine.isTerminal(taskRun.getCurrentStateRun().getStateDefinition()))
                .map(taskRun -> {
                    String state = taskRun.getCurrentStateRun().getStateDefinition().getName();
                    return taskRun.getCurrentStateRun().getStatus() == StateRunStatus.FAILED
                            ? "The script in \"%s\" of task \"%s\" failed, and nothing says what to do then.".formatted(state, taskRun.getTaskDefinitionName())
                            : "Task \"%s\" stopped at \"%s\": no condition leads on from there.".formatted(taskRun.getTaskDefinitionName(), state);
                })
                .collect(Collectors.joining(" "));
        if(!halted.isEmpty())
            return halted;
        String notStarted = workflowRun.getTaskRuns().stream()
                .filter(taskRun -> taskRun.getCurrentStateRun() == null)
                .map(taskRun -> "\"" + taskRun.getTaskDefinitionName() + "\"")
                .collect(Collectors.joining(", "));
        return "Nothing was left to do, but the workflow had not reached its end."
                + (notStarted.isEmpty() ? "" : " Never started: " + notStarted + ".");
    }

    private static boolean isSatisfied(Condition condition, EvaluationContext context){
        return condition != null && condition.isSatisified(context);
    }
}
