package com.Orka.service;

import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.condition.Condition;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.entities.condition.EvaluationContext;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.repository.WorkflowRunRepository;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;
@Service
@Slf4j
@Transactional
public class WorkflowRunEngine {
    private final WorkflowRunRepository workflowRunRepository;
    private final TaskRunEngine taskRunEngine;
    private final StateRunEngine stateRunEngine;

    public WorkflowRunEngine(WorkflowRunRepository workflowRunRepository, TaskRunEngine taskRunEngine, StateRunEngine stateRunEngine) {
        this.workflowRunRepository = workflowRunRepository;
        this.taskRunEngine = taskRunEngine;
        this.stateRunEngine = stateRunEngine;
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
            workflowRun.setStatus(WorkflowRunStatus.COMPLETED);
            workflowRun.setCompletedAt(Instant.now());
        }else if(isSatisfied(workflowRun.getWorkflowDefinition().getFailedCondition(), evaluationContext)){
            workflowRun.setStatus(WorkflowRunStatus.FAILED);
            workflowRun.setCompletedAt(Instant.now());
        }else {
            workflowRun.setStatus(WorkflowRunStatus.RUNNING);
        }
        return workflowRunRepository.save(workflowRun);
    }

    /** A state's script finished; its output is already stored on the state run. */
    public void scriptCompleted(UUID workflowRunId, UUID stateRunId, boolean failed){
        if(failed){
            workflowRunRepository.findByIdForUpdate(workflowRunId).ifPresent(workflowRun ->
                    workflowRun.getTaskRuns().stream()
                            .flatMap(taskRun -> taskRun.getStateRuns().stream())
                            .filter(stateRun -> stateRunId.equals(stateRun.getId()))
                            .findFirst()
                            .ifPresent(taskRunEngine::markScriptFailed));
        }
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

    private static boolean isSatisfied(Condition condition, EvaluationContext context){
        return condition != null && condition.isSatisified(context);
    }
}
