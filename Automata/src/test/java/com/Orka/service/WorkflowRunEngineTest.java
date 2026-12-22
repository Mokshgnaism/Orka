package com.Orka.service;

import com.Orka.ENUM.status.StateRunStatus;
import com.Orka.ENUM.status.TaskRunStatus;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE;
import com.Orka.entities.condition.Condition;
import com.Orka.entities.condition.atomic.StateFailedCondition;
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
import static com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE.WAITING_FOR_INPUT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class WorkflowRunEngineTest {

    private final StateRunEventPublisher publisher = mock(StateRunEventPublisher.class);
    private final TaskRunRepository taskRuns = mock(TaskRunRepository.class);
    private final WorkflowRunRepository runs = mock(WorkflowRunRepository.class);
    private final TaskRunEngine taskRunEngine = new TaskRunEngine(publisher, taskRuns);
    private final WorkflowRunEngine engine = new WorkflowRunEngine(runs, taskRunEngine, new StateRunEngine(), publisher);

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

    private static Condition failed(String task, String state) {
        return Condition.builder().expression("f").atomicConditions(List.of(StateFailedCondition.builder()
                .name("f").taskDefinitionName(task).stateDefinitionName(state).build())).build();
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
        StateRun asking = state("Asking", 1, WAITING_FOR_INPUT, never());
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
        StateRun asking = state("Asking", 1, WAITING_FOR_INPUT, never());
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
        StateRun script = script("Script", never());
        TaskRun task = task("A", script);
        startAt(task, script);
        engine.advanceWorkflow(run.getId(), true);

        engine.scriptCompleted(run.getId(), script.getId(), true);

        assertThat(script.getStatus()).isEqualTo(StateRunStatus.FAILED);
        assertThat(task.getStatus()).isEqualTo(TaskRunStatus.FAILED);
        assertThat(task.getCompletedAt()).isNotNull();
    }

    @Test
    void aFailedScriptTakesTheFailureBranch() {
        StateRun script = script("Script", never());
        StateRun recovered = state("Recovered", 1, COMPLETED, failed("A", "Script"));
        TaskRun task = task("A", script, recovered);
        startAt(task, script);
        engine.advanceWorkflow(run.getId(), true);
        assertThat(task.getCurrentStateRun()).isSameAs(script);

        engine.scriptCompleted(run.getId(), script.getId(), true);

        assertThat(task.getCurrentStateRun()).isSameAs(recovered);
        assertThat(task.getStatus()).isEqualTo(TaskRunStatus.COMPLETED);
        assertThat(script.getStatus()).isEqualTo(StateRunStatus.FAILED);
    }

    @Test
    void theWorkflowsFailedConditionCanReactToAFailedScript() {
        StateRun script = script("Script", never());
        startAt(task("A", script), script);
        definition.setFailedCondition(failed("A", "Script"));
        engine.advanceWorkflow(run.getId(), true);
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.RUNNING);

        engine.scriptCompleted(run.getId(), script.getId(), true);

        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.FAILED);
    }

    @Test
    void aFailureOfAStateTheTaskAlreadyLeftIsIgnored() {
        StateRun script = script("Script", never());
        StateRun done = state("Done", 1, COMPLETED, in("A", "Script"));
        TaskRun task = task("A", script, done);
        startAt(task, script);
        engine.advanceWorkflow(run.getId(), true);
        assertThat(task.getCurrentStateRun()).isSameAs(done);

        engine.scriptCompleted(run.getId(), script.getId(), true);

        assertThat(script.getStatus()).isEqualTo(StateRunStatus.COMPLETED);
        assertThat(task.getStatus()).isEqualTo(TaskRunStatus.COMPLETED);
    }

    // ---- runs that nothing can move any more ----

    private static StateRun script(String name, Condition condition) {
        StateRun state = state(name, 1, RUNNING, condition);
        state.getStateDefinition().setScriptDefinition(new com.Orka.entities.definition.ScriptDefinition());
        return state;
    }

    @Test
    void aRunWaitingForAPersonIsNotStuck() {
        StateRun asking = state("Asking", 1, WAITING_FOR_INPUT, never());
        startAt(task("A", asking), asking);

        engine.advanceWorkflow(run.getId(), true);

        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.RUNNING);
        verify(publisher, org.mockito.Mockito.never()).publishWorkflowFinished(any());
    }

    @Test
    void anAnswerThatLeadsNowhereStopsTheRunAndSaysWhy() {
        StateRun asking = state("Asking", 1, WAITING_FOR_INPUT, never());
        startAt(task("Approval", asking), asking);
        engine.advanceWorkflow(run.getId(), true);
        asking.setAnsweredAt(Instant.now());

        engine.advanceWorkflow(run.getId(), false);
        engine.advanceWorkflow(run.getId(), false);

        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.FAILED);
        assertThat(run.getStatusReason()).contains("Approval").contains("Asking");
        assertThat(run.getCompletedAt()).isNotNull();
        verify(publisher, times(1)).publishWorkflowFinished(run.getId());
    }

    @Test
    void anAnswerThatLeadsNowhereIsFineWhileAnotherTaskIsStillGoing() {
        StateRun asking = state("Asking", 1, WAITING_FOR_INPUT, never());
        StateRun working = script("Working", in("A", "Asking"));
        startAt(task("A", asking), asking);
        task("B", working);
        engine.advanceWorkflow(run.getId(), true);
        asking.setAnsweredAt(Instant.now());

        engine.advanceWorkflow(run.getId(), false);
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.RUNNING);

        working.setOutput(com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode());
        engine.scriptCompleted(run.getId(), working.getId(), false);
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.FAILED);
        assertThat(run.getStatusReason()).contains("Working");
    }

    @Test
    void aStepWithNoWayOnStopsTheRun() {
        StateRun step = state("Step", 1, RUNNING, never());
        startAt(task("A", step), step);

        engine.advanceWorkflow(run.getId(), true);

        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.FAILED);
        assertThat(run.getStatusReason()).contains("Step");
    }

    @Test
    void whenEverythingIsDoneAndNoCompletedConditionWasGivenTheRunIsCompleted() {
        StateRun done = state("Done", 1, COMPLETED, never());
        startAt(task("A", done), done);
        definition.setCompletedCondition(never());

        engine.advanceWorkflow(run.getId(), true);

        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.COMPLETED);
    }

    @Test
    void whenEverythingIsDoneButTheCompletedConditionIsNotMetTheRunIsStopped() {
        StateRun done = state("Done", 1, COMPLETED, never());
        startAt(task("A", done), done);
        task("B", state("Never", 1, COMPLETED, never()));
        definition.setCompletedCondition(in("B", "Never"));

        engine.advanceWorkflow(run.getId(), true);

        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.FAILED);
        assertThat(run.getStatusReason()).isNotBlank();
    }

    @Test
    void anEarlierAnswerDoesNotCountWhenAStateIsEnteredAgain() {
        task("Gate", state("Open", 1, COMPLETED, never())).setCurrentStateDefinitionName("Open");
        StateRun asking = state("Asking", 1, WAITING_FOR_INPUT, in("Gate", "Open"));
        asking.setAnsweredAt(Instant.now());
        TaskRun task = task("T", asking);

        taskRunEngine.update(task);

        assertThat(asking.getAnsweredAt()).isNull();
    }
}
