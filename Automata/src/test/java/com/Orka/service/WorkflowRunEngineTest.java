package com.Orka.service;

import com.Orka.ENUM.status.StateRunStatus;
import com.Orka.ENUM.status.TaskRunStatus;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE;
import com.Orka.entities.condition.Condition;
import com.Orka.entities.condition.atomic.StateFailedCondition;
import com.Orka.entities.bindings.InputBinding;
import com.Orka.entities.condition.atomic.StateInCondition;
import com.Orka.entities.condition.atomic.StateInputCondition;
import com.Orka.entities.datareference.ConstantReference;
import com.Orka.entities.datareference.StateInputReference;
import com.Orka.entities.definition.InputDefinition;
import com.Orka.ENUM.typeEnums.ComparisonOperator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.Orka.entities.definition.StateDefinition;
import com.Orka.entities.definition.TaskDefinition;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.ScriptExecution;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.publisher.StateRunEventPublisher;
import com.Orka.repository.RunEventRepository;
import com.Orka.repository.ScriptExecutionRepository;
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
    private final RunEventRepository events = mock(RunEventRepository.class);
    private final ScriptExecutionRepository scripts = mock(ScriptExecutionRepository.class);
    private final TaskRunEngine taskRunEngine = new TaskRunEngine(publisher, taskRuns, events);
    private final WorkflowRunEngine engine = new WorkflowRunEngine(runs, taskRunEngine, new StateRunEngine(), publisher, events, scripts);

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

        engine.scriptCompleted(run.getId(), script.getId(), "boom");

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

        engine.scriptCompleted(run.getId(), script.getId(), "boom");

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

        engine.scriptCompleted(run.getId(), script.getId(), "boom");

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

        engine.scriptCompleted(run.getId(), script.getId(), "boom");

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
        engine.scriptCompleted(run.getId(), working.getId(), null);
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

    // ---- going back ----

    private static JsonNode json(String text) {
        try { return new ObjectMapper().readTree(text); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** True when the answer (or output) of the given state has the value. */
    private Condition answered(TaskRun task, StateRun state, String field, String value) {
        return Condition.builder().expression("a").atomicConditions(List.of(StateInputCondition.builder().name("a")
                .reference(StateInputReference.builder().taskDefinitionId(task.getTaskDefinition().getId()).stateDefinition(state.getStateDefinition())
                        .taskDefinitionName(task.getTaskDefinitionName()).stateDefinitionName(state.getStateDefinition().getName()).jsonPath("$." + field).build())
                .operator(value == null ? ComparisonOperator.EXISTS : ComparisonOperator.EQUAL).expectedValue(value == null ? null : json(value)).build())).build();
    }

    private void answer(StateRun state, String answer) {
        state.setInput(json(answer));
        state.setAnsweredAt(Instant.now());
        state.setInputProvidedAt(Instant.now());
        engine.advanceWorkflow(run.getId(), false);
    }

    @Test
    void aRejectedDraftGoesBackAndForthUntilItIsApproved() {
        StateRun draft = state("Draft", 0, WAITING_FOR_INPUT, never()), review = state("Review", 0, WAITING_FOR_INPUT, never()), done = state("Done", 0, COMPLETED, never());
        TaskRun task = task("Text", draft, review, done);
        draft.getStateDefinition().setConditionToBecomeActive(answered(task, review, "ok", "false"));
        review.getStateDefinition().setConditionToBecomeActive(answered(task, draft, "text", null));
        done.getStateDefinition().setConditionToBecomeActive(answered(task, review, "ok", "true"));
        startAt(task, draft);
        engine.advanceWorkflow(run.getId(), true);

        for (int round = 1; round <= 3; round++) {
            assertThat(task.getCurrentStateRun()).as("round " + round).isSameAs(draft);
            answer(draft, "{\"text\":\"version " + round + "\"}");
            assertThat(task.getCurrentStateRun()).as("round " + round).isSameAs(review);
            assertThat(review.getAnsweredAt()).isNull();
            answer(review, round < 3 ? "{\"ok\":false}" : "{\"ok\":true}");
        }

        assertThat(task.getCurrentStateRun()).isSameAs(done);
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.COMPLETED);
        assertThat(draft.getPreviousInput()).isEqualTo(json("{\"text\":\"version 2\"}"));
        verify(publisher, times(3)).publishStateRunStartedEvent(draft);
    }

    /** The condition of an earlier state stays true all along; that alone must not pull the task back. */
    @Test
    void anAnswerWithNoWayOnDoesNotFallBackToAnEarlierState() {
        StateRun first = state("First", 0, WAITING_FOR_INPUT, never()), second = state("Second", 0, WAITING_FOR_INPUT, never()), third = state("Third", 0, WAITING_FOR_INPUT, never());
        TaskRun task = task("T", first, second, third);
        second.getStateDefinition().setConditionToBecomeActive(answered(task, first, "a", null));
        third.getStateDefinition().setConditionToBecomeActive(answered(task, second, "b", null));
        startAt(task, first);
        engine.advanceWorkflow(run.getId(), true);
        answer(first, "{\"a\":1}");
        answer(second, "{\"b\":1}");
        answer(third, "{\"c\":1}");

        assertThat(task.getCurrentStateRun()).isSameAs(third);
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.FAILED);
    }

    // ---- values filled in beforehand ----

    private static void bind(StateRun state, String path, String value) {
        InputBinding binding = InputBinding.builder().destinationJsonPath(path).source(ConstantReference.builder().jsonValue(json(value)).build()).build();
        state.getStateDefinition().setInputDefinition(InputDefinition.builder().bindings(List.of(binding)).build());
    }

    @Test
    void anAnswerIsNotOverwrittenByTheValueTheFormStartedWith() {
        StateRun asking = state("Asking", 0, WAITING_FOR_INPUT, never()), other = state("Other", 0, WAITING_FOR_INPUT, never());
        bind(asking, "$.amount", "100");
        startAt(task("A", asking), asking);
        task("B", other).setCurrentStateRun(other);
        engine.advanceWorkflow(run.getId(), true);
        assertThat(asking.getInput()).isEqualTo(json("{\"amount\":100}"));

        answer(asking, "{\"amount\":250}");
        engine.advanceWorkflow(run.getId(), false);

        assertThat(asking.getInput()).isEqualTo(json("{\"amount\":250}"));
    }

    @Test
    void aValueFilledInBeforehandIsNotAnAnswer() {
        StateRun asking = state("Asking", 0, WAITING_FOR_INPUT, never()), big = state("Big", 0, COMPLETED, never());
        TaskRun task = task("A", asking, big);
        bind(asking, "$.amount", "100");
        big.getStateDefinition().setConditionToBecomeActive(answered(task, asking, "amount", "100"));
        startAt(task, asking);
        engine.advanceWorkflow(run.getId(), true);
        assertThat(task.getCurrentStateRun()).isSameAs(asking);

        answer(asking, "{\"amount\":100}");
        assertThat(task.getCurrentStateRun()).isSameAs(big);
    }

    // ---- lost messages ----

    @Test
    void aResultWhoseMessageWasLostIsTakenFromTheDatabase() {
        StateRun running = script("Fetch", never()), done = state("Done", 1, COMPLETED, failed("A", "Fetch"));
        TaskRun task = task("A", running, done);
        startAt(task, running);
        engine.advanceWorkflow(run.getId(), true);
        ScriptExecution attempt = ScriptExecution.builder().visit(running.getEnteredAt()).completedAt(Instant.now().minusSeconds(60)).exitCode(1).error("exited with code 1").build();
        when(scripts.findByStateRun_IdOrderByAttemptNumber(running.getId())).thenReturn(List.of(attempt));

        engine.recover(run.getId());

        assertThat(task.getCurrentStateRun()).isSameAs(done);
    }

    @Test
    void aRunningScriptIsLeftAloneWhenLookingForLostMessages() {
        StateRun running = script("Fetch", never());
        startAt(task("A", running), running);
        engine.advanceWorkflow(run.getId(), true);
        when(scripts.findByStateRun_IdOrderByAttemptNumber(running.getId())).thenReturn(List.of(ScriptExecution.builder().isRunning(true).visit(running.getEnteredAt()).build()));

        engine.recover(run.getId());

        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.RUNNING);
        assertThat(running.getAnsweredAt()).isNull();
    }

    @Test
    void aRunThatWasNeverStartedIsStarted() {
        StateRun asking = state("Asking", 0, WAITING_FOR_INPUT, never());
        startAt(task("A", asking), asking);
        engine.recover(run.getId());
        assertThat(asking.getStatus()).isEqualTo(StateRunStatus.ACTIVE);
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.RUNNING);
    }

    // ---- time limits ----

    @Test
    void whenNobodyAnswersInTimeTheFailureBranchIsTaken() {
        StateRun asking = state("Asking", 0, WAITING_FOR_INPUT, never()), late = state("Late", 0, WAITING_FOR_INPUT, failed("A", "Asking"));
        asking.getStateDefinition().setAnswerWithin(60);
        TaskRun task = task("A", asking, late);
        startAt(task, asking);
        engine.advanceWorkflow(run.getId(), true);

        engine.timeOut(run.getId(), asking.getId());
        assertThat(task.getCurrentStateRun()).as("not due yet").isSameAs(asking);

        asking.setEnteredAt(Instant.now().minusSeconds(61));
        engine.timeOut(run.getId(), asking.getId());
        assertThat(task.getCurrentStateRun()).isSameAs(late);
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.RUNNING);
    }

    @Test
    void aFormFilledInBeforehandIsNoAnswerEvenWhenTheTimeIsUp() {
        StateRun asking = state("Asking", 0, WAITING_FOR_INPUT, never()), big = state("Big", 0, COMPLETED, never());
        TaskRun task = task("A", asking, big);
        bind(asking, "$.amount", "100");
        asking.getStateDefinition().setAnswerWithin(60);
        big.getStateDefinition().setConditionToBecomeActive(answered(task, asking, "amount", "100"));
        startAt(task, asking);
        engine.advanceWorkflow(run.getId(), true);
        asking.setEnteredAt(Instant.now().minusSeconds(61));

        engine.timeOut(run.getId(), asking.getId());

        assertThat(task.getCurrentStateRun()).isSameAs(asking);
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.FAILED);
        assertThat(run.getStatusReason()).contains("Nobody answered");
    }

    @Test
    void aLoopOfScriptsDoesNotGoOnForEver() {
        StateRun here = script("Here", in("T", "There")), there = script("There", in("T", "Here"));
        TaskRun task = task("T", here, there);
        startAt(task, here);
        engine.advanceWorkflow(run.getId(), true);
        for (int i = 0; i < 3000 && run.getStatus() == WorkflowRunStatus.RUNNING; i++) {
            engine.scriptCompleted(run.getId(), task.getCurrentStateRun().getId(), null);
        }
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.FAILED);
        assertThat(run.getStatusReason()).isNotBlank();
    }

    @Test
    void aRunFromMonthsAgoIsEndedInsteadOfGoneOnWith() {
        StateRun running = script("Fetch", never()), next = script("Next", failed("A", "Fetch"));
        TaskRun task = task("A", running, next);
        startAt(task, running);
        engine.advanceWorkflow(run.getId(), true);
        Instant july = Instant.now().minusSeconds(150 * 86_400L);
        run.setStartedAt(july);
        running.setEnteredAt(july);
        when(scripts.findByStateRun_IdOrderByAttemptNumber(running.getId())).thenReturn(List.of(ScriptExecution.builder().completedAt(july).exitCode(1).build()));

        engine.recover(run.getId());

        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.FAILED);
        assertThat(run.getStatusReason()).contains("long ago");
        verify(publisher, org.mockito.Mockito.never()).publishStateRunStartedEvent(next);
    }

    @Test
    void someoneWhoWasAskedMonthsAgoMayStillAnswer() {
        StateRun asking = state("Asking", 0, WAITING_FOR_INPUT, never()), next = script("Next", never());
        TaskRun task = task("A", asking, next);
        next.getStateDefinition().setConditionToBecomeActive(answered(task, asking, "x", null));
        startAt(task, asking);
        engine.advanceWorkflow(run.getId(), true);
        run.setStartedAt(Instant.now().minusSeconds(150 * 86_400L));
        asking.setEnteredAt(run.getStartedAt());

        engine.recover(run.getId());
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.RUNNING);
        answer(asking, "{\"x\":1}");
        assertThat(task.getCurrentStateRun()).isSameAs(next);
    }
}
