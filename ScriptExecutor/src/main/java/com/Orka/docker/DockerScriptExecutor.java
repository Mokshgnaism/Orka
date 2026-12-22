package com.Orka.docker;

import com.Orka.constants.ExecutionContract;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Runs a script in a container. Always returns an outcome; a failure is described in {@link ScriptOutcome#error()}. */
@Service
@Slf4j
public class DockerScriptExecutor {

    private static final Pattern ENVIRONMENT_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private static final Pattern WORKSPACE = Pattern.compile("(orka-\\p{XDigit}{8}(?:-\\p{XDigit}{4}){3}-\\p{XDigit}{12})\\d*");
    private static final Duration DOWNLOAD = Duration.ofMinutes(15);

    private final ExecutorService executorService;

    private Set<Path> withoutContainer = Set.of();
    private final String memory;
    private final String cpus;

    public DockerScriptExecutor(ExecutorService executorService, @Value("${orka.script.memory:1g}") String memory, @Value("${orka.script.cpus:1}") String cpus) {
        this.executorService = executorService;
        this.memory = memory;
        this.cpus = cpus;
    }

    public ScriptOutcome execute(ScriptJob job) {
        ScriptOutcome outcome = executeOnce(job);
        LiveOutput live = job.live();
        return new ScriptOutcome(outcome.exitCode(), live.withoutSecrets(outcome.stdout()), live.withoutSecrets(outcome.stderr()), outcome.output(), live.withoutSecrets(outcome.error()));
    }

    private ScriptOutcome executeOnce(ScriptJob job) {
        if (job.problem() != null) {
            return ScriptOutcome.failure(job.problem());
        }
        // A leading '-' would be read by docker as an option (e.g. --privileged), not as an image.
        if (job.image() == null || job.image().isBlank() || job.image().startsWith("-")) {
            return ScriptOutcome.failure("invalid docker image: '" + job.image() + "'");
        }
        Path workspace = null;
        try {
            ScriptOutcome missing = fetchImage(job);
            if (missing != null) {
                return missing;
            }
            workspace = Files.createTempDirectory("orka-" + job.executionId());
            OBJECT_MAPPER.writeValue(workspace.resolve("input.json").toFile(), job.input());
            Files.writeString(workspace.resolve("command.sh"), script(job.command(), together(job.environment(), job.secrets())));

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

    /** Before the clock starts: a first download can take longer than the script. @return why it failed, or null */
    private ScriptOutcome fetchImage(ScriptJob job) throws IOException, InterruptedException {
        ProcessRunner.Result known = ProcessRunner.run(List.of("docker", "image", "inspect", "--format", "x", job.image()), Duration.ofSeconds(30), () -> { }, executorService);
        if (known.exitCode() == 0) {
            return null;
        }
        job.live().stderr("Downloading the image " + job.image() + "\n");
        ProcessRunner.Result pulled = ProcessRunner.run(List.of("docker", "pull", "--quiet", job.image()), DOWNLOAD, () -> { }, executorService);
        if (pulled.exitCode() == 0) {
            return null;
        }
        return new ScriptOutcome(pulled.exitCode(), "", pulled.stderr(), null, pulled.timedOut()
                ? "the image " + job.image() + " could not be downloaded within " + DOWNLOAD.toMinutes() + " minutes"
                : "the image " + job.image() + " could not be downloaded: " + lastLine(pulled.stderr()));
    }

    private static String lastLine(String text) {
        String[] lines = text.strip().split("\\R");
        return lines[lines.length - 1].strip();
    }

    /** What the exit code says beyond its number. */
    private static String reason(ProcessRunner.Result result) {
        return switch (result.exitCode()) {
            case 0 -> "";
            case 125 -> "Docker could not start the container: " + lastLine(result.stderr());
            case 127 -> "script exited with code 127: a command in it was not found in the image";
            case 137 -> "script was killed, most likely because it used too much memory";
            default -> "script exited with code " + result.exitCode();
        };
    }

    static ScriptOutcome outcome(ProcessRunner.Result result, Path outputFile, Duration timeout) throws IOException {
        if (result.timedOut()) {
            return new ScriptOutcome(result.exitCode(), result.stdout(), result.stderr(), null,
                    "script did not finish within " + timeout.toSeconds() + " seconds");
        }
        JsonNode output = null;
        String error = reason(result);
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

    private static Map<String, String> together(Map<String, String> environment, Map<String, String> secrets) {
        Map<String, String> all = new java.util.LinkedHashMap<>(environment);
        all.putAll(secrets);
        return all;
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

    /**
     * An executor that was killed could not tidy up, and a script's folder has its secrets in it. A folder goes when it
     * had no container twice in a row: once can also mean that it is about to start, or that its output is being read.
     */
    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT1M")
    public void deleteLeftovers() throws InterruptedException {
        try {
            ProcessRunner.Result all = ProcessRunner.run(List.of("docker", "ps", "--all", "--filter", "name=orka-", "--format", "{{.Names}}"), Duration.ofSeconds(30), () -> { }, executorService);
            if (all.exitCode() == 0 && !all.timedOut()) {
                withoutContainer = deleteLeftovers(Path.of(System.getProperty("java.io.tmpdir")), all.stdout().lines().map(String::strip).collect(Collectors.toSet()), withoutContainer);
            }
        } catch (IOException e) {
            log.warn("Could not look for leftover script workspaces", e);
        }
    }

    /** @return the folders to delete next time, unless they have a container by then */
    static Set<Path> deleteLeftovers(Path temp, Set<String> containers, Set<Path> suspects) throws IOException {
        Set<Path> found = new HashSet<>();
        try (DirectoryStream<Path> folders = Files.newDirectoryStream(temp, "orka-*")) {
            for (Path folder : folders) {
                Matcher name = WORKSPACE.matcher(folder.getFileName().toString());
                if (!name.matches() || containers.contains(name.group(1)) || !Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                if (suspects.contains(folder)) {
                    log.info("Deleting {}, left behind by an attempt that is over", folder);
                    deleteQuietly(folder);
                } else {
                    found.add(folder);
                }
            }
        }
        return found;
    }

    private static void deleteQuietly(Path workspace) {
        try {
            FileSystemUtils.deleteRecursively(workspace);
        } catch (IOException e) {
            log.warn("Could not delete script workspace {}", workspace, e);
        }
    }
}
