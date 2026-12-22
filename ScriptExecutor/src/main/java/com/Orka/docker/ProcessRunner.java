package com.Orka.docker;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/** Runs a process while draining its output, so a chatty process can never block on a full pipe. */
final class ProcessRunner {

    /** Output kept per stream; the rest is read and dropped. */
    static final int MAX_CAPTURED_CHARS = 1_000_000;

    record Result(boolean timedOut, int exitCode, String stdout, String stderr) {
    }

    private ProcessRunner() {
    }

    static Result run(List<String> command, Duration timeout, Runnable onTimeout, ExecutorService executor)
            throws IOException, InterruptedException {
        return run(command, timeout, onTimeout, executor, new LiveOutput());
    }

    static Result run(List<String> command, Duration timeout, Runnable onTimeout, ExecutorService executor, LiveOutput live)
            throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).start();
        try {
            process.getOutputStream().close();
            CompletableFuture<String> stdout = CompletableFuture.supplyAsync(() -> drain(process.getInputStream(), live::stdout), executor);
            CompletableFuture<String> stderr = CompletableFuture.supplyAsync(() -> drain(process.getErrorStream(), live::stderr), executor);
            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                onTimeout.run();
                process.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
            }
            return new Result(!finished, finished ? process.exitValue() : ScriptOutcome.NOT_RUN, text(stdout), text(stderr));
        } finally {
            process.destroyForcibly();
        }
    }

    private static String text(CompletableFuture<String> stream) {
        // A grandchild may keep the pipe open after the process is gone; do not wait for it forever.
        return stream.completeOnTimeout("", 10, TimeUnit.SECONDS).exceptionally(e -> "").join();
    }

    private static String drain(InputStream stream, java.util.function.Consumer<String> live) {
        StringBuilder captured = new StringBuilder();
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            char[] buffer = new char[8192];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                int kept = Math.min(read, MAX_CAPTURED_CHARS - captured.length());
                if (kept > 0) {
                    captured.append(buffer, 0, kept);
                    live.accept(new String(buffer, 0, kept));
                }
            }
        } catch (IOException e) {
            if (captured.isEmpty()) {
                throw new UncheckedIOException(e);
            }
        }
        // PostgreSQL text cannot hold NUL characters.
        return captured.toString().replace("\u0000", "");
    }
}
