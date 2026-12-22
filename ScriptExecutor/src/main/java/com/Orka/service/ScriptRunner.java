package com.Orka.service;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Value;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.entities.runtime.TaskRun;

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
import com.Orka.entities.definition.Secret;
import com.Orka.repository.SecretRepository;
import com.Orka.repository.StateRunRepository;
import com.Orka.util.SecretBox;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

@Slf4j
@Service
public class ScriptRunner {
    /** Longer without a sign of life, and whoever ran the script is gone. */
    static final Duration ABANDONED_AFTER = Duration.ofSeconds(60);
    /** A script abandoned longer than this is not run again: what it does may no longer be wanted. */
    static final Duration TOO_LATE_AFTER = Duration.ofHours(1);
    static final Duration LONGEST_WAIT = Duration.ofMinutes(5);
    static final Duration FORGOTTEN_AFTER = Duration.ofDays(7);
    /** An attempt that takes this program down with it must not do so forever. */
    static final int MAX_LOST = 3;

    private final StateRunRepository stateRunRepository;
    private final ScriptExecutionRepository scriptExecutionRepository;
    private final DockerScriptExecutor dockerScriptExecutor;
    private final ScriptCompletionService scriptCompletionService;
    private final ExecutorService executorService;
    private final TransactionTemplate transactions;
    private final SecretRepository secrets;
    private final SecretBox secretBox;
    /** Scripts beyond this many wait for their turn. */
    private final Semaphore turns;
    private final Duration firstWait;
    /** What this program is running or about to run, by execution. */
    private final Map<UUID, ScriptJob> active = new ConcurrentHashMap<>();

    public ScriptRunner(StateRunRepository stateRunRepository, ScriptExecutionRepository scriptExecutionRepository,
                        DockerScriptExecutor dockerScriptExecutor, ScriptCompletionService scriptCompletionService,
                        ExecutorService executorService, TransactionTemplate transactions, @Value("${orka.script.parallel:4}") int parallel,
                        SecretRepository secrets, SecretBox secretBox, @Value("${orka.script.retry-wait:2s}") Duration firstWait) {
        this.firstWait = firstWait;
        this.secrets = secrets;
        this.secretBox = secretBox;
        this.stateRunRepository = stateRunRepository;
        this.scriptExecutionRepository = scriptExecutionRepository;
        this.dockerScriptExecutor = dockerScriptExecutor;
        this.scriptCompletionService = scriptCompletionService;
        this.executorService = executorService;
        this.transactions = transactions;
        this.turns = new Semaphore(parallel, true);
    }

    public void detectAndStartScript(StateRunStartedEvent event) {
        start(UUID.fromString(event.getId()));
    }

    /** Starts the script of a state its task is in, unless that was done already for this visit. */
    void start(UUID stateRunId) {
        ScriptJob job;
        try {
            job = transactions.execute(status -> prepare(stateRunId));
        } catch (DataIntegrityViolationException e) {
            log.warn("The script of state run {} is being started by someone else", stateRunId);
            return;
        }
        // Only after the commit: the other thread updates the row.
        if (job != null) {
            active.put(job.executionId(), job);
            executorService.submit(() -> run(job));
        }
    }

    private ScriptJob prepare(UUID stateRunId) {
        StateRun stateRun = stateRunRepository.findById(stateRunId).orElse(null);
        ScriptDefinition definition = stateRun == null ? null : stateRun.getStateDefinition().getScriptDefinition();
        if (definition == null || !isWanted(stateRun)) {
            return null;
        }
        List<ScriptExecution> attempts = scriptExecutionRepository.findByStateRun_IdOrderByAttemptNumber(stateRunId);
        // Kafka may deliver the event twice; a script is started once per visit.
        if (attempts.stream().anyMatch(attempt -> attempt.getVisit() == null || attempt.getVisit().equals(stateRun.getEnteredAt()))) {
            log.info("The script of state run {} was already started", stateRunId);
            return null;
        }
        return attempt(stateRun, definition, attempts);
    }

    private ScriptJob attempt(StateRun stateRun, ScriptDefinition definition, List<ScriptExecution> earlier) {
        int number = 1 + earlier.stream().mapToInt(ScriptExecution::getAttemptNumber).max().orElse(0);
        ScriptExecution execution = new ScriptExecution();
        execution.setScriptDefinition(definition);
        execution.setStateRun(stateRun);
        execution.setAttemptNumber(number);
        execution.setVisit(stateRun.getEnteredAt());
        execution.setRunning(true);
        execution.setStartedAt(Instant.now());
        execution.setHeartbeatAt(Instant.now());
        execution = scriptExecutionRepository.saveAndFlush(execution);
        ScriptJob job = new ScriptJob(execution.getId(), stateRun.getId(), definition.getDockerImage(),
                definition.getEntryCommand(), environment(definition, stateRun.getTaskRun().getWorkflowRun()),
                stateRun.getInput(), timeout(definition.getTimeout()),
                number, definition.getMaxRetries() == null ? 0 : definition.getMaxRetries())
                .afterTries((int) earlier.stream().filter(tried -> stateRun.getEnteredAt() != null && stateRun.getEnteredAt().equals(tried.getVisit()) && !LOST.equals(tried.getError())).count());
        return withSecrets(job, definition, stateRun.getTaskRun().getWorkflowRun().getWorkflowDefinition().getCreatorName());
    }

    /** Whoever published the workflow gave its scripts access to their own secrets. */
    private ScriptJob withSecrets(ScriptJob job, ScriptDefinition definition, String owner) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String name : definition.secretNames()) {
            Secret secret = secrets.findByOwnerAndName(owner, name).orElse(null);
            if (secret == null) {
                return job.withSecrets(Map.of(), "the secret " + name + " does not exist; " + owner + " can add it in the settings");
            }
            try {
                values.put(name, secretBox.open(owner, name, secret.getSealed()));
            } catch (IllegalStateException e) {
                return job.withSecrets(Map.of(), "the secret " + name + " could not be read: " + e.getMessage());
            }
        }
        return values.isEmpty() ? job : job.withSecrets(values, null);
    }

    /** False once the run is over or the task is somewhere else. */
    private static boolean isWanted(StateRun stateRun) {
        TaskRun taskRun = stateRun.getTaskRun();
        WorkflowRunStatus status = taskRun.getWorkflowRun().getStatus();
        return (status == WorkflowRunStatus.CREATED || status == WorkflowRunStatus.RUNNING)
                && stateRun.getAnsweredAt() == null
                && taskRun.getCurrentStateRun() != null && taskRun.getCurrentStateRun().getId().equals(stateRun.getId());
    }

    /** Twice as long each time: whatever a script depends on may need a moment to come back. */
    static Duration waitBefore(int retry, Duration first) {
        Duration wait = first.multipliedBy(1L << Math.min(retry - 1, 20));
        return wait.compareTo(LONGEST_WAIT) > 0 ? LONGEST_WAIT : wait;
    }

    /** Runs the script, again while it fails and has retries left. Only the last outcome is reported. */
    void run(ScriptJob job) {
        ScriptJob current = job;
        try {
            ScriptOutcome outcome = execute(current);
            int retries = 0;
            while (outcome.failed() && current.canRetry() && isStillWanted(current)) {
                log.warn("Script of state run {} failed on attempt {}: {}", current.stateRunId(), current.attempt(), outcome.error());
                active.remove(current.executionId());
                ScriptJob next = scriptCompletionService.startRetry(current, outcome);
                if (next == null) {
                    return;
                }
                current = next;
                active.put(current.executionId(), current);
                Duration wait = waitBefore(++retries, firstWait);
                current.live().stderr("Waiting " + wait.toSeconds() + " seconds before this try\n");
                Thread.sleep(wait);
                outcome = execute(current);
            }
            scriptCompletionService.complete(current, outcome);
        } catch (Exception e) {
            log.error("Could not store the result of script execution {} (state run {})", current.executionId(), current.stateRunId(), e);
            // Report it as failed rather than leaving the task running forever.
            scriptCompletionService.complete(current, ScriptOutcome.failure("the script's result could not be stored"));
        } finally {
            active.remove(current.executionId());
        }
    }

    private ScriptOutcome execute(ScriptJob job) throws InterruptedException {
        turns.acquire();
        try {
            return isStillWanted(job) ? dockerScriptExecutor.execute(job) : ScriptOutcome.failure("not run: the task has moved on or the run has ended");
        } finally {
            turns.release();
        }
    }

    private boolean isStillWanted(ScriptJob job) {
        return Boolean.TRUE.equals(transactions.execute(status -> stateRunRepository.findById(job.stateRunId()).map(ScriptRunner::isWanted).orElse(false)));
    }

    /** Says that the scripts are alive, stores what they have printed, and stops those that nobody waits for any more. */
    @Scheduled(fixedDelay = 5000)
    public void beat() {
        active.values().forEach(job -> {
            try {
                transactions.executeWithoutResult(status ->
                        scriptExecutionRepository.beat(job.executionId(), Instant.now(), job.live().stdout(), job.live().stderr()));
                if (!isStillWanted(job)) {
                    log.info("Stopping script execution {}: its result is no longer wanted", job.executionId());
                    dockerScriptExecutor.stop(job.executionId());
                }
            } catch (RuntimeException e) {
                log.warn("No heartbeat for script execution {}: {}", job.executionId(), e.toString());
            }
        });
    }

    /** Picks up scripts that were never started, and those whose program stopped while they ran. */
    @Scheduled(initialDelay = 10_000, fixedDelay = 20_000)
    public void recover() {
        stateRunRepository.findUnstartedScripts(Instant.now().minusSeconds(30)).forEach(this::start);
        for (UUID id : scriptExecutionRepository.findAbandoned(Instant.now().minus(ABANDONED_AFTER))) {
            if (active.containsKey(id)) {
                continue;
            }
            try {
                takeOver(id);
            } catch (RuntimeException e) {
                log.warn("Script execution {} could not be taken over: {}", id, e.toString());
            }
        }
    }

    private void takeOver(UUID id) {
        dockerScriptExecutor.stop(id);
        ScriptJob next = transactions.execute(status -> {
            // Only one program wins this.
            if (scriptExecutionRepository.abandon(id, Instant.now().minus(ABANDONED_AFTER), Instant.now()) == 0) {
                return null;
            }
            ScriptExecution lost = scriptExecutionRepository.findById(id).orElseThrow();
            StateRun stateRun = lost.getStateRun();
            Instant lastSeen = lost.getHeartbeatAt() == null ? lost.getStartedAt() : lost.getHeartbeatAt();
            if (!isWanted(stateRun)) {
                return null;
            }
            List<ScriptExecution> attempts = scriptExecutionRepository.findByStateRun_IdOrderByAttemptNumber(stateRun.getId());
            long timesLost = attempts.stream().filter(attempt -> LOST.equals(attempt.getError())).count();
            if (lastSeen.isBefore(Instant.now().minus(FORGOTTEN_AFTER))) {
                return null; // Automata ends such a run; to report the failure could set it in motion again
            }
            if (timesLost >= MAX_LOST || lastSeen.isBefore(Instant.now().minus(TOO_LATE_AFTER))) {
                log.warn("Script execution {} was abandoned and is not run again", id);
                scriptCompletionService.announce(stateRun.getId(), ScriptOutcome.failure(LOST));
                return null;
            }
            log.warn("Script execution {} was abandoned; running the script again", id);
            return attempt(stateRun, lost.getScriptDefinition(), attempts);
        });
        if (next != null) {
            active.put(next.executionId(), next);
            executorService.submit(() -> run(next));
        }
    }

    static final String LOST = "Orka stopped while the script was running";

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
