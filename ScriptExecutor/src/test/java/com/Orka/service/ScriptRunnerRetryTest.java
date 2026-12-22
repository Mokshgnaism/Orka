package com.Orka.service;

import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.docker.DockerScriptExecutor;
import com.Orka.docker.ScriptJob;
import com.Orka.docker.ScriptOutcome;
import com.Orka.entities.definition.ScriptDefinition;
import com.Orka.entities.definition.StateDefinition;
import com.Orka.entities.runtime.ScriptExecution;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.repository.ScriptExecutionRepository;
import com.Orka.repository.StateRunRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ScriptRunnerRetryTest {

    private static final ScriptOutcome FAILURE = ScriptOutcome.failure("boom");
    private static final ScriptOutcome SUCCESS = new ScriptOutcome(0, "", "", null, "");

    /** Runs everything at once, on the calling thread. */
    private static final class Direct extends AbstractExecutorService {
        @Override public void execute(Runnable command) { command.run(); }
        @Override public void shutdown() { }
        @Override public List<Runnable> shutdownNow() { return List.of(); }
        @Override public boolean isShutdown() { return false; }
        @Override public boolean isTerminated() { return false; }
        @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
    }

    private final StateRunRepository states = mock(StateRunRepository.class);
    private final ScriptExecutionRepository executions = mock(ScriptExecutionRepository.class);
    private final DockerScriptExecutor docker = mock(DockerScriptExecutor.class);
    private final ScriptCompletionService completion = mock(ScriptCompletionService.class);
    private final com.Orka.repository.SecretRepository secrets = mock(com.Orka.repository.SecretRepository.class);
    private final com.Orka.util.SecretBox box = new com.Orka.util.SecretBox("a key for tests that is long enough to be one");
    private final ScriptRunner runner = new ScriptRunner(states, executions, docker, completion, new Direct(), new TransactionTemplate(mock(PlatformTransactionManager.class)), 2, secrets, box, Duration.ofMillis(1));
    private final WorkflowRun run = new WorkflowRun();
    private final StateRun state = new StateRun();
    private final List<ScriptExecution> stored = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(completion.startRetry(any(), any())).thenAnswer(call -> call.<ScriptJob>getArgument(0).nextAttempt(UUID.randomUUID()));
        when(docker.execute(any())).thenReturn(SUCCESS);
        run.setStatus(WorkflowRunStatus.RUNNING);
        com.Orka.entities.definition.WorkflowDefinition workflow = new com.Orka.entities.definition.WorkflowDefinition();
        workflow.setCreatorName("ann");
        run.setWorkflowDefinition(workflow);
        StateDefinition definition = new StateDefinition();
        definition.setScriptDefinition(ScriptDefinition.builder().dockerImage("i").entryCommand("c").maxRetries(1).build());
        TaskRun task = new TaskRun();
        task.setWorkflowRun(run);
        task.setCurrentStateRun(state);
        state.setId(UUID.randomUUID());
        state.setStateDefinition(definition);
        state.setTaskRun(task);
        state.setEnteredAt(Instant.now());
        when(states.findById(any())).thenReturn(Optional.of(state));
        when(executions.findByStateRun_IdOrderByAttemptNumber(any())).thenAnswer(call -> List.copyOf(stored));
        when(executions.saveAndFlush(any())).thenAnswer(call -> {
            ScriptExecution execution = call.getArgument(0);
            execution.setId(UUID.randomUUID());
            stored.add(execution);
            return execution;
        });
    }

    private static ScriptJob job(int maxRetries) {
        return new ScriptJob(UUID.randomUUID(), UUID.randomUUID(), "i", "c", Map.of(), null, Duration.ofSeconds(1), 1, maxRetries);
    }

    private ScriptExecution lost(Duration ago) {
        ScriptExecution execution = ScriptExecution.builder().id(UUID.randomUUID()).stateRun(state).scriptDefinition(state.getStateDefinition().getScriptDefinition())
                .attemptNumber(1).visit(state.getEnteredAt()).isRunning(true).startedAt(Instant.now().minus(ago)).build();
        stored.add(execution);
        when(executions.findAbandoned(any())).thenReturn(List.of(execution.getId()));
        when(executions.findById(execution.getId())).thenReturn(Optional.of(execution));
        when(executions.abandon(eq(execution.getId()), any(), any())).thenReturn(1);
        return execution;
    }

    @Test
    void stopsRetryingAsSoonAsTheScriptSucceeds() {
        when(docker.execute(any())).thenReturn(FAILURE, SUCCESS);
        runner.run(job(5));
        verify(docker, times(2)).execute(any());
        verify(completion, times(1)).complete(argThat(job -> job.attempt() == 2), eq(SUCCESS));
    }

    @Test
    void reportsTheFailureOnceAfterTheLastRetry() {
        when(docker.execute(any())).thenReturn(FAILURE);
        runner.run(job(2));
        verify(docker, times(3)).execute(any());
        verify(completion, times(1)).complete(argThat(job -> job.attempt() == 3), eq(FAILURE));
    }

    @Test
    void waitsLongerBeforeEachRetryButNeverForLong() {
        Duration first = Duration.ofSeconds(2);
        assertThat(java.util.stream.IntStream.of(1, 2, 3, 7, 8, 9, 100).mapToLong(retry -> ScriptRunner.waitBefore(retry, first).toSeconds()))
                .containsExactly(2L, 4L, 8L, 128L, 256L, 300L, 300L);
        assertThat(ScriptRunner.waitBefore(100, Duration.ZERO)).isZero();
    }

    @Test
    void doesNotRetryWhenNoneAreConfigured() {
        when(docker.execute(any())).thenReturn(FAILURE);
        runner.run(job(0));
        verify(docker, times(1)).execute(any());
        verify(completion, never()).startRetry(any(), any());
        verify(completion).complete(any(), eq(FAILURE));
    }

    @Test
    void theSameEventTwiceStartsTheScriptOnce() {
        runner.start(state.getId());
        runner.start(state.getId());
        verify(docker, times(1)).execute(any());
    }

    @Test
    void aStateEnteredAgainRunsItsScriptAgainWithAllItsRetries() {
        runner.start(state.getId());
        state.setEnteredAt(state.getEnteredAt().plusSeconds(5));
        when(docker.execute(any())).thenReturn(FAILURE);
        runner.start(state.getId());
        verify(docker, times(3)).execute(any());
        assertThat(stored).extracting(ScriptExecution::getAttemptNumber).containsExactly(1, 2);
    }

    @Test
    void nothingRunsForARunThatIsOver() {
        run.setStatus(WorkflowRunStatus.CANCELLED);
        runner.start(state.getId());
        verify(docker, never()).execute(any());
    }

    @Test
    void aScriptWhoseProgramStoppedIsRunAgain() {
        ScriptExecution lost = lost(Duration.ofMinutes(5));
        runner.recover();
        verify(docker).stop(lost.getId());
        verify(docker).execute(argThat(job -> job.attempt() == 2));
    }

    @Test
    void aScriptTakenOverHasOnlyTheTriesThatWereLeft() {
        state.getStateDefinition().getScriptDefinition().setMaxRetries(3);
        for (int number = 1; number <= 2; number++) {
            stored.add(ScriptExecution.builder().id(UUID.randomUUID()).attemptNumber(number).visit(state.getEnteredAt()).error("exit 1").build());
        }
        lost(Duration.ofMinutes(5)).setAttemptNumber(3);
        stored.getLast().setError(ScriptRunner.LOST);
        when(docker.execute(any())).thenReturn(FAILURE);
        runner.recover();
        verify(docker, times(2)).execute(any()); // four tries in all; the one that was lost does not count
    }

    @Test
    void aScriptAbandonedLongAgoIsReportedAsFailedInsteadOfRunAgain() {
        lost(Duration.ofDays(2));
        runner.recover();
        verify(docker, never()).execute(any());
        verify(completion).announce(eq(state.getId()), argThat(ScriptOutcome::failed));
    }

    @Test
    void aScriptFromMonthsAgoIsOnlyMarkedAsLost() {
        lost(Duration.ofDays(100));
        runner.recover();
        verify(docker, never()).execute(any());
        verify(completion, never()).announce(any(), any());
    }

    @Test
    void aScriptGetsTheSecretsOfWhoeverPublishedTheWorkflow() {
        com.Orka.entities.definition.Secret token = new com.Orka.entities.definition.Secret();
        token.setSealed(box.seal("ann", "TOKEN", "s3cret"));
        when(secrets.findByOwnerAndName("ann", "TOKEN")).thenReturn(Optional.of(token));
        state.getStateDefinition().getScriptDefinition().setSecrets("TOKEN");
        runner.start(state.getId());
        verify(docker).execute(argThat(job -> "s3cret".equals(job.secrets().get("TOKEN")) && !job.toString().contains("s3cret")));
    }

    @Test
    void aMissingSecretIsSaidByName() {
        state.getStateDefinition().getScriptDefinition().setSecrets("NOPE");
        runner.start(state.getId());
        verify(docker).execute(argThat(job -> job.problem().contains("NOPE") && job.secrets().isEmpty()));
    }
}
