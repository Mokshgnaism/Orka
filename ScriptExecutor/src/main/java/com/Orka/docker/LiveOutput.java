package com.Orka.docker;

import java.util.Collection;
import java.util.List;

/**
 * What a running script has printed so far. Written by the threads that read its output, read by the heartbeat.
 * Secrets the script was given are replaced on the way out.
 */
public final class LiveOutput {
    private static final int SHOWN = 20_000;
    private final StringBuffer stdout = new StringBuffer();
    private final StringBuffer stderr = new StringBuffer();
    private final List<String> hidden;

    LiveOutput() {
        this(List.of());
    }

    public LiveOutput(Collection<String> secrets) {
        // The longest first: one may be a part of another. Very short ones would blank out half the text.
        this.hidden = secrets.stream().filter(secret -> secret.length() >= 4).distinct()
                .sorted((a, b) -> b.length() - a.length()).toList();
    }

    void stdout(String text) {
        stdout.append(text);
    }

    public void stderr(String text) {
        stderr.append(text);
    }

    public String stdout() {
        return tail(stdout);
    }

    public String stderr() {
        return tail(stderr);
    }

    public String withoutSecrets(String text) {
        for (String secret : hidden) {
            text = text.replace(secret, "***");
        }
        return text;
    }

    private String tail(StringBuffer text) {
        synchronized (text) {
            // Hidden before it is cut, or half a secret could remain. PostgreSQL text cannot hold NUL characters.
            String shown = withoutSecrets(text.toString()).replace("\u0000", "");
            return shown.substring(Math.max(0, shown.length() - SHOWN));
        }
    }
}
