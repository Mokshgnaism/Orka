package com.Orka.docker;

import com.Orka.constants.ExecutionContract;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.regex.Pattern;

/** Runs a script in a container. Always returns an outcome; a failure is described in {@link ScriptOutcome#error()}. */
@Service
@Slf4j
public class DockerScriptExecutor {

    private static final Pattern ENVIRONMENT_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final ExecutorService executorService;

    private final String memory;
    private final String cpus;

    public DockerScriptExecutor(ExecutorService executorService, @Value("${orka.script.memory:1g}") String memory, @Value("${orka.script.cpus:1}") String cpus) {
        this.executorService = executorService;
        this.memory = memory;
        this.cpus = cpus;
    }

    public ScriptOutcome execute(ScriptJob job) {
        // A leading '-' would be read by docker as an option (e.g. --privileged), not as an image.
        if (job.image() == null || job.image().isBlank() || job.image().startsWith("-")) {
            return ScriptOutcome.failure("invalid docker image: '" + job.image() + "'");
        }
        Path workspace = null;
        try {
            workspace = Files.createTempDirectory("orka-" + job.executionId());
            OBJECT_MAPPER.writeValue(workspace.resolve("input.json").toFile(), job.input());
            Files.writeString(workspace.resolve("command.sh"), script(job.command(), job.environment()));

            String container = container(job.executionId());
            // The command goes in a file: passing it as an argument loses its double quotes on Windows.
            List<String> command = List.of("docker", "run", "--rm", "--init", "--name", container,
                    // One script must not be able to take the whole machine with it.
                    "--memory", memory, "--cpus", cpus, "--pids-limit", "512", "--security-opt", "no-new-privileges",
                    "-v", workspace.toAbsolutePath() + ":" + ExecutionContract.CONTAINER_ROOT,
                    job.image(), "sh", ExecutionContract.COMMAND_FILE);
            // Killing the docker client leaves the container running, so stop the container itself.
            ProcessRunner.Result result = ProcessRunner.run(command, job.timeout(), () -> kill(container), executorService, job.live());
            return outcome(result, workspace.resolve("output.json"), job.timeout());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ScriptOutcome.failure("script execution was interrupted");
        } catch (Exception e) {
            log.error("Script execution {} could not run", job.executionId(), e);
            return ScriptOutcome.failure("script could not be run: " + e.getMessage());
        } finally {
            deleteQuietly(workspace);
        }
    }

    static ScriptOutcome outcome(ProcessRunner.Result result, Path outputFile, Duration timeout) throws IOException {
        if (result.timedOut()) {
            return new ScriptOutcome(result.exitCode(), result.stdout(), result.stderr(), null,
                    "script did not finish within " + timeout.toSeconds() + " seconds");
        }
        JsonNode output = null;
        String error = result.exitCode() == 0 ? "" : "script exited with code " + result.exitCode();
        if (Files.exists(outputFile)) {
            try {
                output = OBJECT_MAPPER.readTree(Files.readString(outputFile));
            } catch (JsonProcessingException e) {
                error = error.isEmpty() ? ExecutionContract.OUTPUT_FILE + " is not valid JSON: " + e.getOriginalMessage() : error;
            }
        } else if (error.isEmpty()) {
            error = "script did not write " + ExecutionContract.OUTPUT_FILE;
        }
        return new ScriptOutcome(result.exitCode(), result.stdout(), result.stderr(), output, error);
    }

    static String script(String command, Map<String, String> environment) {
        StringBuilder script = new StringBuilder();
        environment.forEach((name, value) -> {
            if (!ENVIRONMENT_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("invalid environment variable name: " + name);
            }
            script.append("export ").append(name).append("='").append(value.replace("'", "'\\''")).append("'\n");
        });
        return script.append(command == null ? "" : command.replace("\r\n", "\n")).append('\n').toString();
    }

    private static String container(UUID executionId) {
        return "orka-" + executionId;
    }

    /** Stops the container of an attempt, when there is one. */
    public void stop(UUID executionId) {
        kill(container(executionId));
    }

    private void kill(String container) {
        try {
            ProcessRunner.run(List.of("docker", "kill", container), Duration.ofSeconds(20), () -> { }, executorService);
        } catch (IOException e) {
            log.error("Could not stop container {}", container, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void deleteQuietly(Path workspace) {
        try {
            FileSystemUtils.deleteRecursively(workspace);
        } catch (IOException e) {
            log.warn("Could not delete script workspace {}", workspace, e);
        }
    }
}
