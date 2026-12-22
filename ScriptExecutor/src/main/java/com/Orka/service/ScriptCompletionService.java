package com.Orka.service;

import com.Orka.apiContract.generated.ScriptExecutionResult;
import com.Orka.docker.ScriptJob;
import com.Orka.docker.ScriptOutcome;
import com.Orka.entities.runtime.ScriptExecution;
import com.Orka.entities.runtime.StateRun;
import com.Orka.publisher.KafkaPublisher;
import com.Orka.repository.ScriptExecutionRepository;
import com.Orka.repository.StateRunRepository;
import com.Orka.repository.TaskRunRepository;
import com.Orka.util.AfterCommit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** Stores a script's outcome, then tells the other services. Every started script ends up here, failed or not. */
@Service
public class ScriptCompletionService {

    /** Kafka rejects messages over 1 MB; the full text is in script_execution. */
    static final int MAX_EVENT_CHARS = 10_000;

    private final StateRunRepository stateRunRepository;
    private final ScriptExecutionRepository scriptExecutionRepository;
    private final TaskRunRepository taskRunRepository;
    private final KafkaPublisher kafkaPublisher;

    public ScriptCompletionService(StateRunRepository stateRunRepository,
                                   ScriptExecutionRepository scriptExecutionRepository,
                                   TaskRunRepository taskRunRepository,
                                   KafkaPublisher kafkaPublisher) {
        this.stateRunRepository = stateRunRepository;
        this.scriptExecutionRepository = scriptExecutionRepository;
        this.taskRunRepository = taskRunRepository;
        this.kafkaPublisher = kafkaPublisher;
    }

    /** Stores the failed attempt and records the next one. The other services are not told: the script is still going. */
    @Transactional
    public ScriptJob startRetry(ScriptJob job, ScriptOutcome failure) {
        ScriptExecution failed = finish(job, failure);
        ScriptExecution next = new ScriptExecution();
        next.setScriptDefinition(failed.getScriptDefinition());
        next.setStateRun(failed.getStateRun());
        next.setAttemptNumber(job.attempt() + 1);
        next.setRunning(true);
        next.setStartedAt(Instant.now());
        next = scriptExecutionRepository.save(next);
        taskRunRepository.incrementRetryCount(job.stateRunId());
        return job.nextAttempt(next.getId());
    }

    @Transactional
    public void complete(ScriptJob job, ScriptOutcome outcome) {
        finish(job, outcome);
        if (outcome.output() != null) {
            StateRun stateRun = stateRunRepository.findById(job.stateRunId()).orElseThrow();
            stateRun.setOutput(outcome.output());
        }

        ScriptExecutionResult event = ScriptExecutionResult.newBuilder()
                .setStateRunId(job.stateRunId().toString())
                .setExitCode(outcome.exitCode())
                .setError(outcome.error())
                .setStdout(tail(outcome.stdout()))
                .setStderr(tail(outcome.stderr()))
                .build();
        AfterCommit.run(() -> kafkaPublisher.publish_scriptExecution(event));
    }

    private ScriptExecution finish(ScriptJob job, ScriptOutcome outcome) {
        ScriptExecution execution = scriptExecutionRepository.findById(job.executionId()).orElseThrow();
        execution.setRunning(false);
        execution.setCompletedAt(Instant.now());
        execution.setExitCode(outcome.exitCode());
        execution.setStdout(outcome.stdout());
        execution.setStderr(outcome.stderr());
        return execution;
    }

    private static String tail(String text) {
        return text.length() <= MAX_EVENT_CHARS ? text : text.substring(text.length() - MAX_EVENT_CHARS);
    }
}
