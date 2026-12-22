package com.Orka.service;

import com.Orka.ENUM.status.StateRunStatus;
import com.Orka.ENUM.status.TaskRunStatus;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.ENUM.typeEnums.ComparisonOperator;
import com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE;
import com.Orka.entities.condition.AtomicCondition;
import com.Orka.entities.condition.Condition;
import com.Orka.entities.condition.atomic.StateFailedCondition;
import com.Orka.entities.condition.atomic.StateInCondition;
import com.Orka.entities.condition.atomic.StateInputCondition;
import com.Orka.entities.condition.atomic.StateOutputCondition;
import com.Orka.entities.datareference.StateInputReference;
import com.Orka.entities.datareference.StateOutputReference;
import com.Orka.entities.definition.ScriptDefinition;
import com.Orka.entities.definition.StateDefinition;
import com.Orka.entities.definition.TaskDefinition;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.publisher.StateRunEventPublisher;
import com.Orka.repository.RunEventRepository;
import com.Orka.repository.ScriptExecutionRepository;
import com.Orka.repository.TaskRunRepository;
import com.Orka.repository.WorkflowRunRepository;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Runs random workflows with random answers. Whatever someone draws, a run must never hang and never break. */
class EngineFuzzTest {
    private static final int WORKFLOWS = Integer.getInteger("orka.fuzz", 4000);
    private int answers;
    private final StateRunEventPublisher publisher = mock(StateRunEventPublisher.class, withSettings().stubOnly());
    private final TaskRunRepository taskRuns = mock(TaskRunRepository.class, withSettings().stubOnly());
    private final WorkflowRunRepository runs = mock(WorkflowRunRepository.class, withSettings().stubOnly());
    private final RunEventRepository events = mock(RunEventRepository.class, withSettings().stubOnly());
    private final WorkflowRunEngine engine = new WorkflowRunEngine(runs, new TaskRunEngine(publisher, taskRuns, events), new StateRunEngine(), publisher, events, mock(ScriptExecutionRepository.class, withSettings().stubOnly()));

    private WorkflowRun playing;

    /** Once for all runs: Mockito keeps every stub, and looks through all of them at every call. */
    EngineFuzzTest() {
        when(runs.findByIdForUpdate(any())).thenAnswer(call -> Optional.of(playing));
        when(runs.save(any())).thenAnswer(call -> call.getArgument(0));
        when(taskRuns.findByWorkflowRunAndTaskDefinition_Id(any(), any())).thenAnswer(call -> playing.getTaskRuns().stream()
                .filter(task -> task.getTaskDefinition().getId().equals(call.getArgument(1))).findFirst().orElse(null));
    }

    @Test
    void whateverIsDrawnARunEitherWaitsForSomethingOrIsOver() {
        Map<WorkflowRunStatus, Integer> ends = new EnumMap<>(WorkflowRunStatus.class);
        for (int seed = 0; seed < WORKFLOWS; seed++) {
            try {
                ends.merge(play(new Random(seed)).getStatus(), 1, Integer::sum);
            } catch (AssertionError | RuntimeException e) {
                throw new AssertionError("workflow of seed " + seed, e);
            }
        }
        // Otherwise the workflows are too odd to say much.
        assertThat(ends.get(WorkflowRunStatus.COMPLETED)).isGreaterThan(WORKFLOWS / 50);
        assertThat(answers).isGreaterThan(WORKFLOWS / 2);
    }

    private WorkflowRun play(Random random) {
        WorkflowRun run = draw(random);
        playing = run;
        engine.advanceWorkflow(run.getId(), true);
        check(run);
        for (int step = 0; step < 25 && run.getStatus() == WorkflowRunStatus.RUNNING; step++) {
            List<StateRun> pending = run.getTaskRuns().stream().map(TaskRun::getCurrentStateRun).filter(s -> s != null && TaskRunEngine.isPending(s)).toList();
            StateRun state = pending.get(random.nextInt(pending.size()));
            if (state.getStateDefinition().getScriptDefinition() != null) {
                boolean failed = random.nextInt(3) == 0;
                if (!failed) state.setOutput(JsonNodeFactory.instance.objectNode().put("v", random.nextBoolean()));
                engine.scriptCompleted(run.getId(), state.getId(), failed ? "failed" : null);
            } else if (random.nextInt(6) == 0) {
                state.getStateDefinition().setAnswerWithin(1);
                state.setEnteredAt(Instant.now().minusSeconds(5));
                engine.timeOut(run.getId(), state.getId());
            } else {
                state.setInput(JsonNodeFactory.instance.objectNode().put("v", random.nextBoolean()));
                state.setInputProvidedAt(Instant.now());
                state.setAnsweredAt(Instant.now());
                engine.advanceWorkflow(run.getId(), false);
            }
            answers++;
            check(run);
            // Looking again, or hearing the same news twice, changes nothing.
            List<Object> before = summary(run);
            engine.advanceWorkflow(run.getId(), random.nextBoolean());
            engine.recover(run.getId());
            engine.scriptCompleted(run.getId(), UUID.randomUUID(), null);
            assertThat(summary(run)).isEqualTo(before);
        }
        return run;
    }

    private static List<Object> summary(WorkflowRun run) {
        List<Object> all = new ArrayList<>(List.of(run.getStatus()));
        run.getTaskRuns().forEach(t -> { all.add(t.getStatus()); all.add(String.valueOf(t.getCurrentStateDefinitionName())); t.getStateRuns().forEach(s -> all.add(s.getStatus() + " " + s.getVisits())); });
        return all;
    }

    private static void check(WorkflowRun run) {
        boolean pending = run.getTaskRuns().stream().map(TaskRun::getCurrentStateRun).anyMatch(s -> s != null && TaskRunEngine.isPending(s));
        if (run.getStatus() == WorkflowRunStatus.RUNNING) {
            assertThat(pending).as("a run that goes on waits for something").isTrue();
            assertThat(run.getCompletedAt()).isNull();
        } else {
            assertThat(run.getStatus()).isIn(WorkflowRunStatus.COMPLETED, WorkflowRunStatus.FAILED);
            assertThat(run.getCompletedAt()).isNotNull();
        }
        for (TaskRun task : run.getTaskRuns()) {
            StateRun current = task.getCurrentStateRun();
            assertThat(task.getStateRuns().stream().filter(s -> s.getStatus() == StateRunStatus.ACTIVE && s != current)).as("only the current state is active").isEmpty();
            if (current == null) {
                assertThat(task.getStatus()).isEqualTo(TaskRunStatus.READY);
                continue;
            }
            assertThat(task.getCurrentStateDefinitionName()).isEqualTo(current.getStateDefinition().getName());
            assertThat(current.getEnteredAt()).isNotNull();
            assertThat(task.getStatus() == TaskRunStatus.COMPLETED).isEqualTo(current.getStateDefinition().getInternalState() == ORKA_INTERNAL_STATE.COMPLETED);
        }
    }

    private WorkflowRun draw(Random random) {
        WorkflowDefinition definition = new WorkflowDefinition();
        WorkflowRun run = new WorkflowRun();
        run.setId(UUID.randomUUID());
        run.setStatus(WorkflowRunStatus.CREATED);
        run.setWorkflowDefinition(definition);
        run.setVariables(new ArrayList<>());
        run.setTaskRuns(new ArrayList<>());
        List<StateRun> all = new ArrayList<>();
        for (int t = 0, tasks = 1 + random.nextInt(3); t < tasks; t++) {
            TaskDefinition taskDefinition = new TaskDefinition();
            taskDefinition.setId(UUID.randomUUID());
            TaskRun task = TaskRun.builder().id(UUID.randomUUID()).taskDefinition(taskDefinition).taskDefinitionName("T" + t).workflowRun(run).status(TaskRunStatus.READY).stateRuns(new ArrayList<>()).build();
            for (int s = 0, states = 1 + random.nextInt(4); s < states; s++) {
                StateDefinition state = new StateDefinition();
                state.setId(UUID.randomUUID());
                state.setName("S" + s);
                state.setPriority(random.nextInt(5) == 0 ? 1 : 0);
                switch (random.nextInt(5)) {
                    case 0, 1 -> state.setInternalState(ORKA_INTERNAL_STATE.WAITING_FOR_INPUT);
                    case 2 -> { state.setInternalState(ORKA_INTERNAL_STATE.RUNNING); state.setScriptDefinition(new ScriptDefinition()); }
                    case 3 -> state.setInternalState(ORKA_INTERNAL_STATE.COMPLETED);
                    default -> state.setInternalState(random.nextBoolean() ? ORKA_INTERNAL_STATE.RUNNING : ORKA_INTERNAL_STATE.ABORTED);
                }
                StateRun stateRun = StateRun.builder().id(UUID.randomUUID()).taskRun(task).stateDefinition(state).status(StateRunStatus.WAITING).build();
                task.getStateRuns().add(stateRun);
                all.add(stateRun);
            }
            run.getTaskRuns().add(task);
        }
        for (StateRun state : all) {
            state.getStateDefinition().setConditionToBecomeActive(random.nextInt(8) == 0 ? never() : condition(random, all));
        }
        definition.setCompletedCondition(condition(random, all));
        definition.setFailedCondition(random.nextInt(3) == 0 ? condition(random, all) : never());
        StateRun start = all.get(random.nextInt(all.size()));
        definition.setStartState(start.getStateDefinition());
        definition.setStartTaskDefinitionId(start.getTaskRun().getTaskDefinition().getId());
        return run;
    }

    private static Condition never() {
        return Condition.builder().expression("").atomicConditions(List.of()).build();
    }

    private static Condition condition(Random random, List<StateRun> all) {
        List<AtomicCondition> atoms = new ArrayList<>();
        StringBuilder expression = new StringBuilder();
        for (int i = 0, n = 1 + random.nextInt(3) / 2 + random.nextInt(2); i < n; i++) {
            if (i > 0) expression.append(random.nextBoolean() ? " && " : " || ");
            if (random.nextInt(8) == 0) expression.append("!");
            expression.append("c").append(i);
            atoms.add(atom(random, "c" + i, all.get(random.nextInt(all.size()))));
        }
        return Condition.builder().expression(expression.toString()).atomicConditions(atoms).build();
    }

    private static AtomicCondition atom(Random random, String name, StateRun of) {
        String task = of.getTaskRun().getTaskDefinitionName(), state = of.getStateDefinition().getName();
        UUID taskId = of.getTaskRun().getTaskDefinition().getId();
        var expected = JsonNodeFactory.instance.booleanNode(random.nextBoolean());
        return switch (random.nextInt(5)) {
            case 0 -> StateFailedCondition.builder().name(name).taskDefinitionName(task).stateDefinitionName(state).build();
            case 1 -> StateInCondition.builder().name(name).taskDefinitionName(task).stateDefinitionName(state).build();
            default -> of.getStateDefinition().getScriptDefinition() != null
                    ? StateOutputCondition.builder().name(name).operator(ComparisonOperator.EQUAL).expectedValue(expected).reference(StateOutputReference.builder()
                            .taskDefinitionId(taskId).stateDefinition(of.getStateDefinition()).taskDefinitionName(task).stateDefinitionName(state).jsonPath("$.v").build()).build()
                    : StateInputCondition.builder().name(name).operator(ComparisonOperator.EQUAL).expectedValue(expected).reference(StateInputReference.builder()
                            .taskDefinitionId(taskId).stateDefinition(of.getStateDefinition()).taskDefinitionName(task).stateDefinitionName(state).jsonPath("$.v").build()).build();
        };
    }
}
