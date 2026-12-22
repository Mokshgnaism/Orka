package com.Orka.docker;

/** What a running script has printed so far. Written by the threads that read its output, read by the heartbeat. */
public final class LiveOutput {
    private static final int SHOWN = 20_000;
    private final StringBuffer stdout = new StringBuffer();
    private final StringBuffer stderr = new StringBuffer();

    void stdout(String text) {
        stdout.append(text);
    }

    void stderr(String text) {
        stderr.append(text);
    }

    public String stdout() {
        return tail(stdout);
    }

    public String stderr() {
        return tail(stderr);
    }

    private static String tail(StringBuffer text) {
        synchronized (text) {
            // PostgreSQL text cannot hold NUL characters.
            return text.substring(Math.max(0, text.length() - SHOWN)).replace("\u0000", "");
        }
    }
}
