package com.Orka.docker;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/**
 * Everything needed to run one attempt of a script, copied out of the entities so it is safe to use on another thread.
 *
 * @param attempt    1 for the first run
 * @param maxRetries how many more times to run after the first one fails
 * @param firstAttempt the number of the attempt this visit of the state began with; earlier ones belong to earlier visits
 * @param live output so far, for whoever is watching
 */
public record ScriptJob(UUID executionId, UUID stateRunId, String image, String command,
                        Map<String, String> environment, JsonNode input, Duration timeout,
                        int attempt, int maxRetries, int firstAttempt, LiveOutput live) {

    public ScriptJob(UUID executionId, UUID stateRunId, String image, String command, Map<String, String> environment,
                     JsonNode input, Duration timeout, int attempt, int maxRetries) {
        this(executionId, stateRunId, image, command, environment, input, timeout, attempt, maxRetries, attempt, new LiveOutput());
    }


    public boolean canRetry() {
        return attempt - firstAttempt < maxRetries;
    }

    public ScriptJob nextAttempt(UUID nextExecutionId) {
        return new ScriptJob(nextExecutionId, stateRunId, image, command, environment, input, timeout, attempt + 1, maxRetries, firstAttempt, new LiveOutput());
    }
}
