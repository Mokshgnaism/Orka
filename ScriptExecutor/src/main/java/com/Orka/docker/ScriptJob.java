package com.Orka.docker;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/** Everything needed to run one script, copied out of the entities so it is safe to use on another thread. */
public record ScriptJob(UUID executionId, UUID stateRunId, String image, String command,
                        Map<String, String> environment, JsonNode input, Duration timeout) {
}
