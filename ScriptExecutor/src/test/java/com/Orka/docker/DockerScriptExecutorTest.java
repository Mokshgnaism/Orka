package com.Orka.docker;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DockerScriptExecutorTest {

    @TempDir
    Path directory;

    private ScriptOutcome outcome(int exitCode, String output) throws Exception {
        Path file = directory.resolve("output.json");
        if (output != null) Files.writeString(file, output);
        return DockerScriptExecutor.outcome(new ProcessRunner.Result(false, exitCode, "", ""), file, Duration.ofSeconds(5));
    }

    @Test
    void validOutputIsASuccess() throws Exception {
        ScriptOutcome outcome = outcome(0, "{\"ok\":true}");
        assertThat(outcome.error()).isBlank();
        assertThat(outcome.output().get("ok").asBoolean()).isTrue();
    }

    @Test
    void malformedOutputIsAReportedFailure() throws Exception {
        assertThat(outcome(0, "not json{").error()).contains("not valid JSON");
    }

    @Test
    void missingOutputIsAReportedFailure() throws Exception {
        assertThat(outcome(0, null).error()).contains("did not write");
    }

    @Test
    void aNonZeroExitIsAFailureThatKeepsItsOutput() throws Exception {
        ScriptOutcome outcome = outcome(3, "{\"reason\":\"x\"}");
        assertThat(outcome.error()).contains("code 3");
        assertThat(outcome.output().get("reason").asText()).isEqualTo("x");
    }

    @Test
    void environmentValuesAreQuotedForTheShell() {
        assertThat(DockerScriptExecutor.script("run", Map.of("A", "it's $HOME")))
                .isEqualTo("export A='it'\\''s $HOME'\nrun\n");
        assertThatThrownBy(() -> DockerScriptExecutor.script("run", Map.of("A;rm", "x")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anImageThatLooksLikeADockerOptionIsRejected() {
        ScriptJob job = new ScriptJob(UUID.randomUUID(), UUID.randomUUID(), "--privileged", "x", Map.of(), null, Duration.ofSeconds(1), 1, 0);
        assertThat(new DockerScriptExecutor(null, "1g", "1").execute(job).error()).contains("invalid docker image");
    }

    @Test
    void whatDockerSaysIsPutInWords() throws Exception {
        Path none = directory.resolve("none.json");
        assertThat(DockerScriptExecutor.outcome(new ProcessRunner.Result(false, 125, "", "docker: a\nno such network"), none, Duration.ofSeconds(5)).error()).contains("could not start").endsWith("no such network");
        assertThat(DockerScriptExecutor.outcome(new ProcessRunner.Result(false, 137, "", ""), none, Duration.ofSeconds(5)).error()).contains("memory");
        assertThat(DockerScriptExecutor.outcome(new ProcessRunner.Result(false, 127, "", ""), none, Duration.ofSeconds(5)).error()).contains("not found");
    }

    /** An executor that was killed leaves them behind, with the script's secrets in them. */
    @Test
    void foldersWithoutAContainerTwiceInARowAreDeleted() throws Exception {
        UUID over = UUID.randomUUID(), running = UUID.randomUUID(), starting = UUID.randomUUID();
        for (String name : java.util.List.of("orka-" + over + "123", "orka-" + running + "123", "orka-" + starting + "123", "orka-notes", "other")) {
            Files.writeString(Files.createDirectory(directory.resolve(name)).resolve("command.sh"), "export KEY='secret'");
        }

        var suspects = DockerScriptExecutor.deleteLeftovers(directory, java.util.Set.of("orka-" + running), java.util.Set.of());
        assertThat(directory.resolve("orka-" + over + "123")).exists();

        DockerScriptExecutor.deleteLeftovers(directory, java.util.Set.of("orka-" + running, "orka-" + starting), suspects);
        try (var left = Files.list(directory)) {
            assertThat(left.map(p -> p.getFileName().toString()))
                    .containsExactlyInAnyOrder("orka-" + running + "123", "orka-" + starting + "123", "orka-notes", "other");
        }
    }
}
