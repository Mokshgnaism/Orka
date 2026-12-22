package com.Orka.docker;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

@Timeout(60)
class ProcessRunnerTest {

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    @TempDir
    Path directory;

    @AfterEach
    void close() {
        executor.shutdownNow();
    }

    private List<String> java(String body) throws Exception {
        Path source = Files.writeString(directory.resolve("Main.java"),
                "public class Main { public static void main(String[] a) throws Exception { " + body + " } }");
        return List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), source.toString());
    }

    /** Far more than a pipe buffer holds: reading only after the process exits would deadlock. */
    @Test
    void largeOutputDoesNotBlockTheProcess() throws Exception {
        ProcessRunner.Result result = ProcessRunner.run(
                java("System.out.print(\"x\".repeat(500_000)); System.err.print(\"y\".repeat(500_000)); System.exit(3);"),
                Duration.ofSeconds(40), () -> { }, executor);

        assertThat(result.timedOut()).isFalse();
        assertThat(result.exitCode()).isEqualTo(3);
        assertThat(result.stdout()).hasSize(500_000);
        assertThat(result.stderr()).hasSize(500_000);
    }

    @Test
    void aProcessPastItsTimeoutIsStopped() throws Exception {
        AtomicBoolean stopped = new AtomicBoolean();
        long start = System.nanoTime();

        ProcessRunner.Result result = ProcessRunner.run(
                java("Thread.sleep(60_000);"), Duration.ofSeconds(2), () -> stopped.set(true), executor);

        assertThat(result.timedOut()).isTrue();
        assertThat(stopped).isTrue();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(25));
    }
}
