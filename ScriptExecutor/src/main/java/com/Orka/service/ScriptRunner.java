package com.Orka.service;

import com.Orka.apiContract.generated.StateRunStartedEvent;
import com.Orka.constants.ExecutionContract;
import com.Orka.docker.DockerScriptExecutor;
import com.Orka.docker.ScriptJob;
import com.Orka.docker.ScriptOutcome;
import com.Orka.entities.definition.ScriptDefinition;
import com.Orka.entities.runtime.ScriptExecution;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.internal.VariableDefinition;
import com.Orka.repository.ScriptExecutionRepository;
import com.Orka.repository.StateRunRepository;
import com.Orka.util.AfterCommit;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

@Slf4j
@Transactional
@Service
public class ScriptRunner {
    private final StateRunRepository stateRunRepository;
    private final ScriptExecutionRepository scriptExecutionRepository;
    private final DockerScriptExecutor dockerScriptExecutor;
    private final ScriptCompletionService scriptCompletionService;
    private final ExecutorService executorService;

    public ScriptRunner(StateRunRepository stateRunRepository, ScriptExecutionRepository scriptExecutionRepository,
                        DockerScriptExecutor dockerScriptExecutor, ScriptCompletionService scriptCompletionService,
                        ExecutorService executorService) {
        this.stateRunRepository = stateRunRepository;
        this.scriptExecutionRepository = scriptExecutionRepository;
        this.dockerScriptExecutor = dockerScriptExecutor;
        this.scriptCompletionService = scriptCompletionService;
        this.executorService = executorService;
    }

    public void detectAndStartScript(StateRunStartedEvent event) {
        StateRun stateRun = stateRunRepository.findById(UUID.fromString(event.getId())).orElse(null);
        if (stateRun == null) {
            log.error("State run not found for event {}", event);
            return;
        }
        ScriptDefinition definition = stateRun.getStateDefinition().getScriptDefinition();
        if (definition == null) {
            log.info("State run {} has no script [human task]", stateRun.getId());
            return;
        }
        // Kafka may deliver the event twice; a script is started once per state run.
        if (scriptExecutionRepository.existsByStateRun_Id(stateRun.getId())) {
            log.warn("Script for state run {} was already started; ignoring the event", stateRun.getId());
            return;
        }

        ScriptExecution execution = new ScriptExecution();
        execution.setScriptDefinition(definition);
        execution.setStateRun(stateRun);
        execution.setAttemptNumber(1);
        execution.setRunning(true);
        execution.setStartedAt(Instant.now());
        execution = scriptExecutionRepository.save(execution);

        ScriptJob job = new ScriptJob(execution.getId(), stateRun.getId(), definition.getDockerImage(),
                definition.getEntryCommand(), environment(definition, stateRun.getTaskRun().getWorkflowRun()),
                stateRun.getInput(), timeout(definition.getTimeout()),
                1, definition.getMaxRetries() == null ? 0 : definition.getMaxRetries());
        // The other thread updates the execution row, so it must be committed first.
        AfterCommit.run(() -> executorService.submit(() -> run(job)));
    }

    /** Runs the script, again while it fails and has retries left. Only the last outcome is reported. */
    void run(ScriptJob job) {
        try {
            ScriptOutcome outcome = dockerScriptExecutor.execute(job);
            while (outcome.failed() && job.canRetry()) {
                log.warn("Script of state run {} failed on attempt {} of {}: {}", job.stateRunId(), job.attempt(), job.maxRetries() + 1, outcome.error());
                job = scriptCompletionService.startRetry(job, outcome);
                outcome = dockerScriptExecutor.execute(job);
            }
            scriptCompletionService.complete(job, outcome);
        } catch (Exception e) {
            log.error("Could not store the result of script execution {} (state run {})", job.executionId(), job.stateRunId(), e);
            // Report it as failed rather than leaving the task running forever.
            scriptCompletionService.complete(job, ScriptOutcome.failure("the script's result could not be stored"));
        }
    }

    static Duration timeout(Integer seconds) {
        return Duration.ofSeconds(seconds == null || seconds <= 0 ? ExecutionContract.DEFAULT_TIMEOUT_SECONDS : seconds);
    }

    /** The run's value of each declared variable, or its default when the run has none. */
    static Map<String, String> environment(ScriptDefinition definition, WorkflowRun run) {
        Map<String, String> environment = new LinkedHashMap<>();
        if (definition.getEnvironmentVariables() == null) {
            return environment;
        }
        for (VariableDefinition variable : definition.getEnvironmentVariables()) {
            JsonNode value = run.getVariables() == null ? null : run.getVariables().stream()
                    .filter(candidate -> variable.getName().equals(candidate.getName()))
                    .map(candidate -> candidate.getValue())
                    .filter(java.util.Objects::nonNull)
                    .findFirst().orElse(null);
            if (value == null) {
                value = variable.getDefaultValue();
            }
            if (value != null && !value.isNull()) {
                environment.put(variable.getName(), text(value));
            }
        }
        return environment;
    }

    private static String text(JsonNode value) {
        // Protobuf numbers are doubles: 100 is stored as 100.0, but a script expects 100.
        if (value.isNumber() && value.decimalValue().stripTrailingZeros().scale() <= 0) {
            return value.decimalValue().toBigInteger().toString();
        }
        return value.isValueNode() ? value.asText() : value.toString();
    }
}
