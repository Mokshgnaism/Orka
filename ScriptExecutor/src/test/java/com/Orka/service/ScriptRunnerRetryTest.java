package com.Orka.service;

import com.Orka.docker.DockerScriptExecutor;
import com.Orka.docker.ScriptJob;
import com.Orka.docker.ScriptOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ScriptRunnerRetryTest {

    private static final ScriptOutcome FAILURE = ScriptOutcome.failure("boom");
    private static final ScriptOutcome SUCCESS = new ScriptOutcome(0, "", "", null, "");

    private final DockerScriptExecutor docker = mock(DockerScriptExecutor.class);
    private final ScriptCompletionService completion = mock(ScriptCompletionService.class);
    private final ScriptRunner runner = new ScriptRunner(null, null, docker, completion, null);

    @BeforeEach
    void setUp() {
        when(completion.startRetry(any(), any())).thenAnswer(call -> call.<ScriptJob>getArgument(0).nextAttempt(UUID.randomUUID()));
    }

    private static ScriptJob job(int maxRetries) {
        return new ScriptJob(UUID.randomUUID(), UUID.randomUUID(), "i", "c", Map.of(), null, Duration.ofSeconds(1), 1, maxRetries);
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
    void doesNotRetryWhenNoneAreConfigured() {
        when(docker.execute(any())).thenReturn(FAILURE);
        runner.run(job(0));
        verify(docker, times(1)).execute(any());
        verify(completion, never()).startRetry(any(), any());
        verify(completion).complete(any(), eq(FAILURE));
    }
}
