package com.Orka.service;

import com.Orka.apiContract.generated.ScriptExecutionResult;
import com.Orka.docker.ScriptJob;
import com.Orka.docker.ScriptOutcome;
import com.Orka.entities.runtime.ScriptExecution;
import com.Orka.publisher.KafkaPublisher;
import com.Orka.repository.ScriptExecutionRepository;
import com.Orka.repository.StateRunRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ScriptCompletionServiceTest {

    @Test
    void aFailureIsStoredAndPublishedWithItsStateRunId() {
        ScriptExecutionRepository executions = mock(ScriptExecutionRepository.class);
        KafkaPublisher publisher = mock(KafkaPublisher.class);
        ScriptJob job = new ScriptJob(UUID.randomUUID(), UUID.randomUUID(), "i", "c", Map.of(), null, Duration.ofSeconds(1));
        ScriptExecution execution = new ScriptExecution();
        execution.setRunning(true);
        when(executions.findById(job.executionId())).thenReturn(Optional.of(execution));

        new ScriptCompletionService(mock(StateRunRepository.class), executions, publisher)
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
    void theConfiguredTimeoutIsInSecondsAndZeroMeansTheDefault() {
        assertThat(ScriptRunner.timeout(60)).isEqualTo(Duration.ofSeconds(60));
        assertThat(ScriptRunner.timeout(0)).isEqualTo(Duration.ofSeconds(500));
        assertThat(ScriptRunner.timeout(null)).isEqualTo(Duration.ofSeconds(500));
    }
}
