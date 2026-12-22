package com.Orka.service;

import com.Orka.apiContract.generated.ScriptExecutionResult;
import com.Orka.docker.ScriptJob;
import com.Orka.docker.ScriptOutcome;
import com.Orka.entities.runtime.ScriptExecution;
import com.Orka.publisher.KafkaPublisher;
import com.Orka.repository.ScriptExecutionRepository;
import com.Orka.repository.StateRunRepository;
import com.Orka.repository.TaskRunRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ScriptCompletionServiceTest {

    @Test
    void aFailureIsStoredAndPublishedWithItsStateRunId() {
        ScriptExecutionRepository executions = mock(ScriptExecutionRepository.class);
        KafkaPublisher publisher = mock(KafkaPublisher.class);
        ScriptJob job = new ScriptJob(UUID.randomUUID(), UUID.randomUUID(), "i", "c", Map.of(), null, Duration.ofSeconds(1), 1, 0);
        ScriptExecution execution = new ScriptExecution();
        execution.setRunning(true);
        when(executions.findById(job.executionId())).thenReturn(Optional.of(execution));

        StateRunRepository states = mock(StateRunRepository.class);
        when(states.findById(any())).thenReturn(Optional.of(new com.Orka.entities.runtime.StateRun()));
        new ScriptCompletionService(states, executions, mock(TaskRunRepository.class), publisher)
                .complete(job, new ScriptOutcome(-1, "x".repeat(2_000_000), "", null, "timed out"));

        assertThat(execution.isRunning()).isFalse();
        assertThat(execution.getCompletedAt()).isNotNull();
        ArgumentCaptor<ScriptExecutionResult> event = ArgumentCaptor.forClass(ScriptExecutionResult.class);
        verify(publisher).publish_scriptExecution(event.capture());
        assertThat(event.getValue().getStateRunId()).isEqualTo(job.stateRunId().toString());
        assertThat(event.getValue().getError()).isEqualTo("timed out");
        assertThat(event.getValue().getSerializedSize()).isLessThan(1_000_000);
    }

    @Test
    void aRetryClosesTheFailedAttemptAndOpensTheNextWithoutTellingAnyone() {
        ScriptExecutionRepository executions = mock(ScriptExecutionRepository.class);
        TaskRunRepository taskRuns = mock(TaskRunRepository.class);
        KafkaPublisher publisher = mock(KafkaPublisher.class);
        ScriptJob job = new ScriptJob(UUID.randomUUID(), UUID.randomUUID(), "i", "c", Map.of(), null, Duration.ofSeconds(1), 1, 2);
        ScriptExecution first = new ScriptExecution();
        first.setRunning(true);
        UUID nextId = UUID.randomUUID();
        when(executions.findById(job.executionId())).thenReturn(Optional.of(first));
        when(executions.save(any())).thenAnswer(call -> {
            ScriptExecution saved = call.getArgument(0);
            saved.setId(nextId);
            assertThat(saved.getAttemptNumber()).isEqualTo(2);
            assertThat(saved.isRunning()).isTrue();
            return saved;
        });

        ScriptJob next = new ScriptCompletionService(mock(StateRunRepository.class), executions, taskRuns, publisher)
                .startRetry(job, new ScriptOutcome(3, "", "oops", null, "script exited with code 3"));

        assertThat(first.isRunning()).isFalse();
        assertThat(first.getExitCode()).isEqualTo(3);
        assertThat(next.executionId()).isEqualTo(nextId);
        assertThat(next.attempt()).isEqualTo(2);
        verify(taskRuns).incrementRetryCount(job.stateRunId());
        verifyNoInteractions(publisher);
    }

    @Test
    void theConfiguredTimeoutIsInSecondsAndZeroMeansTheDefault() {
        assertThat(ScriptRunner.timeout(60)).isEqualTo(Duration.ofSeconds(60));
        assertThat(ScriptRunner.timeout(0)).isEqualTo(Duration.ofSeconds(500));
        assertThat(ScriptRunner.timeout(null)).isEqualTo(Duration.ofSeconds(500));
    }
}
