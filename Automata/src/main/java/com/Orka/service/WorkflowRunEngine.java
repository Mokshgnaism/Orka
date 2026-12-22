package com.Orka.service;

import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.condition.Condition;
import com.Orka.ENUM.status.StateRunStatus;
import com.Orka.ENUM.status.TaskRunStatus;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE;
import com.Orka.entities.condition.EvaluationContext;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.publisher.StateRunEventPublisher;
import com.Orka.entities.runtime.RunEvent;
import com.Orka.repository.RunEventRepository;
import com.Orka.repository.ScriptExecutionRepository;
import com.Orka.entities.runtime.ScriptExecution;
import com.Orka.entities.runtime.StateRun;
import com.Orka.repository.WorkflowRunRepository;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.stream.Collectors;
@Service
@Slf4j
@Transactional
public class WorkflowRunEngine {
    static final int MAX_VISITS = 1000;
    /** A run in which nothing happened for so long is not set in motion again by itself. */
    static final Duration FORGOTTEN_AFTER = Duration.ofDays(7);

    private final WorkflowRunRepository workflowRunRepository;
    private final TaskRunEngine taskRunEngine;
    private final StateRunEngine stateRunEngine;
    private final StateRunEventPublisher eventPublisher;
    private final RunEventRepository events;
    private final ScriptExecutionRepository scripts;

    public WorkflowRunEngine(WorkflowRunRepository workflowRunRepository, TaskRunEngine taskRunEngine, StateRunEngine stateRunEngine, StateRunEventPublisher eventPublisher, RunEventRepository events, ScriptExecutionRepository scripts) {
        this.events = events;
        this.scripts = scripts;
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

        boolean settled = advanceTasks(workflowRun);

        EvaluationContext evaluationContext = new EvaluationContext(workflowRun,workflowRun.getWorkflowDefinition());
        String endless = settled ? endlessReason(workflowRun)
                : "The conditions of this workflow lead round in circles, so it never comes to rest. " + whereTheyAre(workflowRun);
        if(endless != null){
            finish(workflowRun, WorkflowRunStatus.FAILED, endless);
            return workflowRunRepository.save(workflowRun);
        }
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
    public void scriptCompleted(UUID workflowRunId, UUID stateRunId, String error){
        boolean failed = error != null;
        workflowRunRepository.findByIdForUpdate(workflowRunId).ifPresent(workflowRun ->
                workflowRun.getTaskRuns().stream()
                        .flatMap(taskRun -> taskRun.getStateRuns().stream())
                        .filter(stateRun -> stateRunId.equals(stateRun.getId()))
                        .findFirst()
                        // Delivered twice, or for a visit that is over: the result has been dealt with.
                        .filter(stateRun -> stateRun.getAnsweredAt() == null && stateRun.getEnteredAt() != null)
                        .ifPresent(stateRun -> {
                            stateRun.setAnsweredAt(Instant.now());
                            events.save(RunEvent.of(failed ? RunEvent.Kind.SCRIPT_FAILED : RunEvent.Kind.SCRIPT_FINISHED, stateRun, null, error));
                            if(failed)
                                taskRunEngine.markFailed(stateRun);
                        }));
        advanceWorkflow(workflowRunId, false);
    }

    /** Nobody answered in time. The state counts as failed, so a wire for that can lead on. */
    public void timeOut(UUID workflowRunId, UUID stateRunId){
        WorkflowRun workflowRun = workflowRunRepository.findByIdForUpdate(workflowRunId).orElse(null);
        if(workflowRun == null || workflowRun.getStatus() != WorkflowRunStatus.RUNNING)
            return;
        // Read again now that the run is locked: the answer may just have come.
        StateRun late = workflowRun.getTaskRuns().stream().map(TaskRun::getCurrentStateRun)
                .filter(current -> current != null && stateRunId.equals(current.getId()))
                .filter(current -> current.dueAt() != null && !current.dueAt().isAfter(Instant.now()))
                .findFirst().orElse(null);
        if(late == null)
            return;
        late.setAnsweredAt(Instant.now());
        taskRunEngine.markFailed(late);
        events.save(RunEvent.of(RunEvent.Kind.TIMED_OUT, late, null, null));
        advanceWorkflow(workflowRunId, false);
    }

    /** Catches up with whatever a lost message left undone. */
    public void recover(UUID workflowRunId){
        WorkflowRun workflowRun = workflowRunRepository.findByIdForUpdate(workflowRunId).orElse(null);
        if(workflowRun == null || workflowRun.getStatus() == null || workflowRun.getTaskRuns() == null)
            return;
        if(lastActivity(workflowRun).isBefore(Instant.now().minus(FORGOTTEN_AFTER))){
            // To go on now would run scripts that nobody expects any more. Someone who is still asked may answer, though.
            boolean asks = workflowRun.getTaskRuns().stream().map(TaskRun::getCurrentStateRun).anyMatch(current -> current != null
                    && current.getStateDefinition().getInternalState() == ORKA_INTERNAL_STATE.WAITING_FOR_INPUT && TaskRunEngine.isPending(current));
            boolean open = workflowRun.getStatus() == WorkflowRunStatus.CREATED || workflowRun.getStatus() == WorkflowRunStatus.RUNNING;
            if(open && !asks)
                finish(workflowRun, WorkflowRunStatus.FAILED, "This run came to a halt long ago. Orka ended it instead of going on with it so late.");
            return;
        }
        Instant settled = Instant.now().minusSeconds(20);
        workflowRun.getTaskRuns().stream()
                .map(TaskRun::getCurrentStateRun)
                .filter(current -> current != null && current.getStateDefinition().getScriptDefinition() != null && TaskRunEngine.isPending(current))
                .toList() // what follows changes these tasks
                .forEach(current -> lastAttempt(current)
                        .filter(attempt -> !attempt.isRunning() && attempt.getCompletedAt() != null && attempt.getCompletedAt().isBefore(settled))
                        .ifPresent(attempt -> {
                            log.warn("The result of the script of state run {} never arrived; taking it from the database", current.getId());
                            scriptCompleted(workflowRunId, current.getId(), errorOf(attempt, current));
                        }));
        advanceWorkflow(workflowRunId, true);
    }

    /** Ends a run that cannot be worked on at all, for example because its definition refers to something that does not exist. */
    public void giveUp(UUID workflowRunId, String why){
        workflowRunRepository.findByIdForUpdate(workflowRunId)
                .filter(run -> run.getStatus() == WorkflowRunStatus.CREATED || run.getStatus() == WorkflowRunStatus.RUNNING)
                .ifPresent(run -> finish(run, WorkflowRunStatus.FAILED, "Orka cannot go on with this run: " + why + "."));
    }

    private static Instant lastActivity(WorkflowRun workflowRun){
        return Stream.concat(Stream.ofNullable(workflowRun.getStartedAt()), workflowRun.getTaskRuns().stream()
                        .filter(taskRun -> taskRun.getStateRuns() != null).flatMap(taskRun -> taskRun.getStateRuns().stream())
                        .flatMap(stateRun -> Stream.of(Optional.ofNullable(stateRun.getEnteredAt()), Optional.ofNullable(stateRun.getExitedAt()), Optional.ofNullable(stateRun.getAnsweredAt()), Optional.ofNullable(stateRun.getInputProvidedAt()))
                                .flatMap(Optional::stream)))
                .max(Instant::compareTo).orElse(Instant.now());
    }

    private Optional<ScriptExecution> lastAttempt(StateRun stateRun){
        List<ScriptExecution> attempts = scripts.findByStateRun_IdOrderByAttemptNumber(stateRun.getId()).stream()
                .filter(attempt -> attempt.getVisit() == null || attempt.getVisit().equals(stateRun.getEnteredAt())).toList();
        return attempts.isEmpty() ? Optional.empty() : Optional.of(attempts.getLast());
    }

    private static String errorOf(ScriptExecution attempt, StateRun stateRun){
        if(attempt.getError() != null)
            return attempt.getError().isBlank() ? null : attempt.getError();
        // Attempts from before errors were stored.
        return Integer.valueOf(0).equals(attempt.getExitCode()) && stateRun.getOutput() != null ? null : "the script failed";
    }

    /**
     * One task's move can satisfy a condition of a task that was already checked, and no further event
     * would arrive for it. So repeat until nothing moves.
     *
     * @return false when it never comes to rest: the conditions lead round in circles without anyone doing anything
     */
    private boolean advanceTasks(WorkflowRun workflowRun){
        int maxPasses = 1 + 2 * workflowRun.getTaskRuns().stream().mapToInt(taskRun -> taskRun.getStateRuns().size()).sum();
        for(int pass = 0; pass < maxPasses; pass++){
            workflowRun.getTaskRuns().stream()
                    .flatMap(taskRun -> taskRun.getStateRuns().stream())
                    .forEach(stateRunEngine::updateInput);
            boolean moved = false;
            for(TaskRun taskRun : workflowRun.getTaskRuns()){
                moved |= taskRunEngine.update(taskRun);
            }
            if(!moved)
                return true;
        }
        log.warn("Workflow run {} still changing after {} passes; its conditions form a cycle", workflowRun.getId(), maxPasses);
        return false;
    }

    private static String whereTheyAre(WorkflowRun workflowRun){
        return workflowRun.getTaskRuns().stream().filter(taskRun -> taskRun.getStateRuns().stream().anyMatch(stateRun -> stateRun.getVisits() != null && stateRun.getVisits() > 1))
                .map(taskRun -> "Task \"%s\" keeps changing between %s.".formatted(taskRun.getTaskDefinitionName(), taskRun.getStateRuns().stream()
                        .filter(stateRun -> stateRun.getVisits() != null && stateRun.getVisits() > 1)
                        .map(stateRun -> "\"" + stateRun.getStateDefinition().getName() + "\"").collect(Collectors.joining(" and "))))
                .collect(Collectors.joining(" "));
    }

    /** A loop that no person is part of can go on for ever, running its scripts again and again. */
    private static String endlessReason(WorkflowRun workflowRun){
        return workflowRun.getTaskRuns().stream()
                .flatMap(taskRun -> taskRun.getStateRuns().stream())
                .filter(stateRun -> stateRun.getVisits() != null && stateRun.getVisits() > MAX_VISITS)
                .map(stateRun -> "Task \"%s\" was in \"%s\" more than %d times. The workflow seems to go round in circles."
                        .formatted(stateRun.getTaskRun().getTaskDefinitionName(), stateRun.getStateDefinition().getName(), MAX_VISITS))
                .findFirst().orElse(null);
    }

    private void finish(WorkflowRun workflowRun, WorkflowRunStatus status, String reason){
        workflowRun.setStatus(status);
        workflowRun.setStatusReason(reason);
        workflowRun.setCompletedAt(Instant.now());
        events.save(RunEvent.of(status == WorkflowRunStatus.COMPLETED ? RunEvent.Kind.COMPLETED : reason != null ? RunEvent.Kind.STOPPED : RunEvent.Kind.FAILED, workflowRun, null, reason));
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
                            ? taskRun.getCurrentStateRun().getStateDefinition().getInternalState() == ORKA_INTERNAL_STATE.WAITING_FOR_INPUT
                            ? "Nobody answered \"%s\" of task \"%s\" in time, and nothing says what to do then.".formatted(state, taskRun.getTaskDefinitionName())
                            : "The script in \"%s\" of task \"%s\" failed, and nothing says what to do then.".formatted(state, taskRun.getTaskDefinitionName())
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
