package com.Orka.service;

import com.Orka.ENUM.status.StateRunStatus;
import com.Orka.ENUM.status.TaskRunStatus;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE;
import com.Orka.entities.condition.Condition;
import com.Orka.entities.condition.EvaluationContext;
import com.Orka.entities.definition.StateDefinition;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.publisher.StateRunEventPublisher;
import com.Orka.repository.TaskRunRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
public class TaskRunEngine {
    private final StateRunEventPublisher stateRunEventPublisher;
    private final TaskRunRepository taskRunRepository;

    public TaskRunEngine(StateRunEventPublisher stateRunEventPublisher, TaskRunRepository taskRunRepository) {
        this.stateRunEventPublisher = stateRunEventPublisher;
        this.taskRunRepository = taskRunRepository;
    }

    /**
     * Moves the task to the state its conditions now call for.
     *
     * @return true when the task changed state
     */
    public boolean update(TaskRun taskRun) {
        WorkflowRun workflowRun = taskRun.getWorkflowRun();
        WorkflowRunStatus runStatus = workflowRun.getStatus();
        if (runStatus == WorkflowRunStatus.COMPLETED || runStatus == WorkflowRunStatus.FAILED || runStatus == WorkflowRunStatus.CANCELLED) {
            return false;
        }
        if (taskRun.getStateRuns() == null) {
            return false;
        }
        EvaluationContext context = new EvaluationContext(workflowRun, workflowRun.getWorkflowDefinition());
        List<StateRun> satisfied = taskRun.getStateRuns().stream()
                .filter(stateRun -> isSatisfied(stateRun.getStateDefinition().getConditionToBecomeActive(), context))
                .toList();
        if (satisfied.isEmpty()) {
            return false;
        }
        StateRun next = choose(satisfied, taskRun.getCurrentStateRun());
        if (next == taskRun.getCurrentStateRun()) {
            return false;
        }
        enter(taskRun, next);
        return true;
    }

    /**
     * Highest priority wins. Conditions usually stay true once met, so on a tie the task moves forward to a
     * state it has not visited yet; it stays put if it is already in a terminal state or nothing new is left.
     */
    private static StateRun choose(List<StateRun> satisfied, StateRun current) {
        int top = satisfied.stream().mapToInt(TaskRunEngine::priority).max().orElseThrow();
        List<StateRun> candidates = satisfied.stream().filter(stateRun -> priority(stateRun) == top).toList();
        boolean currentIsCandidate = current != null && candidates.contains(current);
        if (currentIsCandidate && isTerminal(current.getStateDefinition())) {
            return current;
        }
        return candidates.stream()
                .filter(stateRun -> stateRun != current && stateRun.getEnteredAt() == null)
                .findFirst()
                .orElse(currentIsCandidate ? current : candidates.getFirst());
    }

    public void setStart(WorkflowRun workflowRun) {
        StateDefinition startState = workflowRun.getWorkflowDefinition().getStartState();
        UUID startTaskDefinitionId = workflowRun.getWorkflowDefinition().getStartTaskDefinitionId();
        TaskRun startTask = taskRunRepository.findByWorkflowRunAndTaskDefinition_Id(workflowRun, startTaskDefinitionId);
        if (startTask == null) {
            throw new IllegalStateException("No start task run found for task definition " + startTaskDefinitionId);
        }
        StateRun startStateRun = startTask.getStateRuns().stream()
                .filter(stateRun -> startState.getId().equals(stateRun.getStateDefinition().getId()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Start state run not found"));
        enter(startTask, startStateRun);
        taskRunRepository.save(startTask);
    }

    /**
     * The script of this state failed and has no retries left. The task is failed unless a condition
     * (usually a state_failed one) then moves it to another state.
     */
    public void markScriptFailed(StateRun stateRun) {
        TaskRun taskRun = stateRun.getTaskRun();
        if (taskRun.getCurrentStateRun() == null || !stateRun.getId().equals(taskRun.getCurrentStateRun().getId())) {
            log.info("Ignoring the failed script of state run {}: the task has already moved on", stateRun.getId());
            return;
        }
        Instant now = Instant.now();
        stateRun.setStatus(StateRunStatus.FAILED);
        stateRun.setExitedAt(now);
        taskRun.setStatus(TaskRunStatus.FAILED);
        taskRun.setCompletedAt(now);
    }

    private void enter(TaskRun taskRun, StateRun next) {
        Instant now = Instant.now();
        StateRun previous = taskRun.getCurrentStateRun();
        if (previous != null && previous != next && previous.getExitedAt() == null) {
            previous.setStatus(StateRunStatus.COMPLETED);
            previous.setExitedAt(now);
        }

        StateDefinition definition = next.getStateDefinition();
        boolean terminal = isTerminal(definition);
        boolean aborted = definition.getInternalState() == ORKA_INTERNAL_STATE.ABORTED;

        next.setEnteredAt(now);
        // A person is asked again; a script runs only once per run, so its result stays valid.
        if (definition.getInternalState() == ORKA_INTERNAL_STATE.WAITING_FOR_INPUT) {
            next.setAnsweredAt(null);
        }
        next.setExitedAt(terminal ? now : null);
        next.setStatus(!terminal ? StateRunStatus.ACTIVE : aborted ? StateRunStatus.CANCELLED : StateRunStatus.COMPLETED);

        taskRun.setCurrentStateRun(next);
        taskRun.setCurrentState(definition);
        taskRun.setCurrentStateDefinitionName(definition.getName());
        if (taskRun.getStartedAt() == null) {
            taskRun.setStartedAt(now);
        }
        taskRun.setCompletedAt(terminal ? now : null);
        taskRun.setStatus(!terminal ? TaskRunStatus.RUNNING : aborted ? TaskRunStatus.CANCELLED : TaskRunStatus.COMPLETED);

        log.info("Task {} entered state {}", taskRun.getTaskDefinitionName(), definition.getName());
        stateRunEventPublisher.publishStateRunStartedEvent(next);
    }

    /** True while an answer or a script result is still to come, so that the task may yet move. */
    static boolean isPending(StateRun current) {
        StateDefinition definition = current.getStateDefinition();
        boolean awaitsSomething = definition.getInternalState() == ORKA_INTERNAL_STATE.WAITING_FOR_INPUT
                || definition.getScriptDefinition() != null;
        return awaitsSomething && current.getAnsweredAt() == null;
    }

    static boolean isTerminal(StateDefinition definition) {
        return definition.getInternalState() == ORKA_INTERNAL_STATE.COMPLETED
                || definition.getInternalState() == ORKA_INTERNAL_STATE.ABORTED;
    }

    private static int priority(StateRun stateRun) {
        Integer priority = stateRun.getStateDefinition().getPriority();
        return priority == null ? 0 : priority;
    }

    private static boolean isSatisfied(Condition condition, EvaluationContext context) {
        return condition != null && condition.isSatisified(context);
    }
}
