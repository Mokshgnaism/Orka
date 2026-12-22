package com.Orka.service;

import com.Orka.ENUM.status.StateRunStatus;
import com.Orka.ENUM.status.TaskRunStatus;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE;
import com.Orka.entities.condition.Condition;
import com.Orka.entities.condition.atomic.StateInCondition;
import com.Orka.entities.definition.StateDefinition;
import com.Orka.entities.definition.TaskDefinition;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.publisher.StateRunEventPublisher;
import com.Orka.repository.TaskRunRepository;
import com.Orka.repository.WorkflowRunRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE.COMPLETED;
import static com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE.RUNNING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class WorkflowRunEngineTest {

    private final StateRunEventPublisher publisher = mock(StateRunEventPublisher.class);
    private final TaskRunRepository taskRuns = mock(TaskRunRepository.class);
    private final WorkflowRunRepository runs = mock(WorkflowRunRepository.class);
    private final TaskRunEngine taskRunEngine = new TaskRunEngine(publisher, taskRuns);
    private final WorkflowRunEngine engine = new WorkflowRunEngine(runs, taskRunEngine, new StateRunEngine());

    private final WorkflowDefinition definition = new WorkflowDefinition();
    private final WorkflowRun run = new WorkflowRun();

    @BeforeEach
    void setUp() {
        run.setId(UUID.randomUUID());
        run.setStatus(WorkflowRunStatus.CREATED);
        run.setWorkflowDefinition(definition);
        run.setTaskRuns(new ArrayList<>());
        when(runs.findByIdForUpdate(run.getId())).thenReturn(Optional.of(run));
        when(runs.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private static Condition never() {
        return Condition.builder().expression("").atomicConditions(List.of()).build();
    }

    private static Condition in(String task, String state) {
        return Condition.builder().expression("c").atomicConditions(List.of(StateInCondition.builder()
                .name("c").taskDefinitionName(task).stateDefinitionName(state).build())).build();
    }

    private TaskRun task(String name, StateRun... states) {
        TaskDefinition taskDefinition = new TaskDefinition();
        taskDefinition.setId(UUID.randomUUID());
        TaskRun task = TaskRun.builder().id(UUID.randomUUID()).taskDefinition(taskDefinition).taskDefinitionName(name)
                .workflowRun(run).status(TaskRunStatus.READY).stateRuns(new ArrayList<>(List.of(states))).build();
        for (StateRun state : states) state.setTaskRun(task);
        run.getTaskRuns().add(task);
        return task;
    }

    private static StateRun state(String name, int priority, ORKA_INTERNAL_STATE internal, Condition condition) {
        StateDefinition state = new StateDefinition();
        state.setId(UUID.randomUUID());
        state.setName(name);
        state.setPriority(priority);
        state.setInternalState(internal);
        state.setConditionToBecomeActive(condition);
        return StateRun.builder().id(UUID.randomUUID()).stateDefinition(state).status(StateRunStatus.WAITING).build();
    }

    private void startAt(TaskRun task, StateRun state) {
        definition.setStartState(state.getStateDefinition());
        definition.setStartTaskDefinitionId(task.getTaskDefinition().getId());
        when(taskRuns.findByWorkflowRunAndTaskDefinition_Id(run, task.getTaskDefinition().getId())).thenReturn(task);
    }

    @Test
    void startingRecordsTheLifecycleOfTheStartState() {
        StateRun asking = state("Asking", 1, RUNNING, never());
        TaskRun task = task("A", asking);
        startAt(task, asking);

        engine.advanceWorkflow(run.getId(), true);

        assertThat(asking.getStatus()).isEqualTo(StateRunStatus.ACTIVE);
        assertThat(asking.getEnteredAt()).isNotNull();
        assertThat(task.getStatus()).isEqualTo(TaskRunStatus.RUNNING);
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.RUNNING);
        verify(publisher, times(1)).publishStateRunStartedEvent(asking);
    }

    @Test
    void aRedeliveredCreatedEventDoesNotRestartTheRun() {
        StateRun asking = state("Asking", 1, RUNNING, never());
        startAt(task("A", asking), asking);

        engine.advanceWorkflow(run.getId(), true);
        engine.advanceWorkflow(run.getId(), true);

        verify(publisher, times(1)).publishStateRunStartedEvent(asking);
    }

    /** Tasks are listed in the reverse of their dependency order, so a single pass is not enough. */
    @Test
    void movesCascadeThroughDependentTasksAndCompleteTheRun() {
        StateRun lastDone = state("LastDone", 1, COMPLETED, in("Middle", "MiddleDone"));
        StateRun middleDone = state("MiddleDone", 1, COMPLETED, in("First", "FirstDone"));
        StateRun firstDone = state("FirstDone", 1, COMPLETED, never());
        TaskRun last = task("Last", lastDone);
        task("Middle", middleDone);
        startAt(task("First", firstDone), firstDone);
        definition.setCompletedCondition(in("Last", "LastDone"));

        engine.advanceWorkflow(run.getId(), true);

        assertThat(last.getStatus()).isEqualTo(TaskRunStatus.COMPLETED);
        assertThat(last.getCompletedAt()).isNotNull();
        assertThat(last.getCurrentState()).isSameAs(lastDone.getStateDefinition());
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.COMPLETED);
        assertThat(run.getCompletedAt()).isNotNull();
    }

    @Test
    void aHigherPriorityStateWinsEvenWhenTheCurrentStateIsListedFirst() {
        task("Gate", state("Open", 1, COMPLETED, never())).setCurrentStateDefinitionName("Open");
        StateRun low = state("Low", 1, RUNNING, in("Gate", "Open"));
        StateRun high = state("High", 5, RUNNING, in("Gate", "Open"));
        TaskRun task = task("T", low, high);
        task.setCurrentStateRun(low);
        low.setEnteredAt(Instant.now());

        assertThat(taskRunEngine.update(task)).isTrue();
        assertThat(task.getCurrentStateRun()).isSameAs(high);
        assertThat(low.getStatus()).isEqualTo(StateRunStatus.COMPLETED);
        assertThat(low.getExitedAt()).isNotNull();
    }

    @Test
    void theCurrentHighestPriorityStateIsNotEnteredAgain() {
        task("Gate", state("Open", 1, COMPLETED, never())).setCurrentStateDefinitionName("Open");
        StateRun low = state("Low", 1, RUNNING, in("Gate", "Open"));
        StateRun high = state("High", 5, RUNNING, in("Gate", "Open"));
        TaskRun task = task("T", low, high);
        task.setCurrentStateRun(high);

        assertThat(taskRunEngine.update(task)).isFalse();
        verifyNoInteractions(publisher);
    }

    @Test
    void onEqualPriorityTheTaskMovesForwardOnceAndThenStays() {
        task("Gate", state("Open", 1, COMPLETED, never())).setCurrentStateDefinitionName("Open");
        StateRun buying = state("Buying", 1, RUNNING, in("Gate", "Open"));
        StateRun done = state("Done", 1, COMPLETED, in("Gate", "Open"));
        TaskRun task = task("Buy", buying, done);
        task.setCurrentStateRun(buying);
        buying.setEnteredAt(Instant.now());

        assertThat(taskRunEngine.update(task)).isTrue();
        assertThat(task.getCurrentStateRun()).isSameAs(done);
        assertThat(taskRunEngine.update(task)).isFalse();
    }

    @Test
    void aFailedScriptMarksItsStateAndTaskFailed() {
        StateRun script = state("Script", 1, RUNNING, never());
        TaskRun task = task("A", script);
        startAt(task, script);
        engine.advanceWorkflow(run.getId(), true);

        engine.scriptCompleted(run.getId(), script.getId(), true);

        assertThat(script.getStatus()).isEqualTo(StateRunStatus.FAILED);
        assertThat(task.getStatus()).isEqualTo(TaskRunStatus.FAILED);
    }
}
