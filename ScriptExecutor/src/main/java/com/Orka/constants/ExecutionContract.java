package com.Orka.constants;

public final class ExecutionContract {
    public static final String CONTAINER_ROOT = "/orka";
    public static final String INPUT_FILE = "/orka/input.json";
    public static final String OUTPUT_FILE = "/orka/output.json";
    public static final String COMMAND_FILE = "/orka/command.sh";
    /** Seconds; used when the script definition sets no timeout. */
    public static final int DEFAULT_TIMEOUT_SECONDS = 500;
}
