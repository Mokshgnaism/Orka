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
 */
public record ScriptJob(UUID executionId, UUID stateRunId, String image, String command,
                        Map<String, String> environment, JsonNode input, Duration timeout,
                        int attempt, int maxRetries) {

    public boolean canRetry() {
        return attempt <= maxRetries;
    }

    public ScriptJob nextAttempt(UUID nextExecutionId) {
        return new ScriptJob(nextExecutionId, stateRunId, image, command, environment, input, timeout, attempt + 1, maxRetries);
    }
}
