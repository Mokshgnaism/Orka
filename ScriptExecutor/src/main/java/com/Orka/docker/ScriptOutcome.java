package com.Orka.docker;

import com.fasterxml.jackson.databind.JsonNode;

/** @param error blank when the script succeeded, otherwise why it did not */
public record ScriptOutcome(int exitCode, String stdout, String stderr, JsonNode output, String error) {

    public static final int NOT_RUN = -1;

    public boolean failed() {
        return !error.isBlank();
    }

    public static ScriptOutcome failure(String error) {
        return new ScriptOutcome(NOT_RUN, "", "", null, error);
    }
}
