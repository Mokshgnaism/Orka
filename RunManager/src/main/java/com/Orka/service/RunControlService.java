package com.Orka.service;

import com.Orka.ENUM.AuthEnums.TASK_RUN_AUTH_ROLE;
import com.Orka.ENUM.status.StateRunStatus;
import com.Orka.ENUM.status.TaskRunStatus;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE;
import com.Orka.apiContract.generated.AssignTaskRequest;
import com.Orka.apiContract.generated.ProtoHttpResponse;
import com.Orka.apiContract.generated.RunActionRequest;
import com.Orka.apiContract.generated.RunActionResponse;
import com.Orka.apiContract.generated.ScriptAttemptDTO;
import com.Orka.apiContract.generated.TaskRunLogs;
import com.Orka.authorization.Action;
import com.Orka.authorization.AuthorizationException;
import com.Orka.authorization.AuthorizationService;
import com.Orka.authorization.ResourceRef;
import com.Orka.entities.authorization.TaskRunAuthorization;
import com.Orka.entities.definition.StateDefinition;
import com.Orka.entities.runtime.RunEvent;
import com.Orka.entities.runtime.ScriptExecution;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.repository.RunEventRepository;
import com.Orka.repository.ScriptExecutionRepository;
import com.Orka.repository.TaskRunRepository;
import com.Orka.repository.UserRepository;
import com.Orka.repository.WorkflowRunRepository;
import com.Orka.service.publisher.TaskRunEventPublisher;
import com.Orka.util.AfterCommit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** What people do to a run from outside: cancel it, do a task again, read what its scripts printed. */
@Service
@Transactional
public class RunControlService {
    private final WorkflowRunRepository workflowRuns;
    private final TaskRunRepository taskRuns;
    private final ScriptExecutionRepository scripts;
    private final RunEventRepository events;
    private final AuthorizationService authorization;
    private final TaskRunEventPublisher publisher;
    private final UserRepository users;

    public RunControlService(WorkflowRunRepository workflowRuns, TaskRunRepository taskRuns, ScriptExecutionRepository scripts,
                             RunEventRepository events, AuthorizationService authorization, TaskRunEventPublisher publisher, UserRepository users) {
        this.users = users;
        this.workflowRuns = workflowRuns;
        this.taskRuns = taskRuns;
        this.scripts = scripts;
        this.events = events;
        this.authorization = authorization;
        this.publisher = publisher;
    }

    public RunActionResponse cancel(RunActionRequest request) {
        UUID id = TaskRunService.parseId(request.getId());
        // Locked before anything is read, so that Automata cannot move the run at the same moment.
        WorkflowRun run = id == null ? null : workflowRuns.findByIdForUpdate(id).orElse(null);
        if (run == null) {
            return answer(404, "workflow run not found");
        }
        try {
            authorization.require(request.getUsername(), Action.MANAGE_ACCESS, ResourceRef.workflowRun(id));
        } catch (AuthorizationException e) {
            return answer(e.statusCode(), e.getMessage());
        }
        if (isOver(run)) {
            return answer(409, "this workflow has already ended");
        }
        Instant now = Instant.now();
        run.setStatus(WorkflowRunStatus.CANCELLED);
        run.setStatusReason("Cancelled by " + request.getUsername() + ".");
        run.setCompletedAt(now);
        for (TaskRun taskRun : run.getTaskRuns()) {
            if (taskRun.getStatus() == TaskRunStatus.RUNNING) {
                taskRun.setStatus(TaskRunStatus.CANCELLED);
                taskRun.setCompletedAt(now);
            }
        }
        events.save(RunEvent.of(RunEvent.Kind.CANCELLED, run, request.getUsername(), null));
        AfterCommit.run(() -> publisher.publishWorkflowFinished(id));
        return answer(200, "");
    }

    public RunActionResponse retry(RunActionRequest request) {
        UUID id = TaskRunService.parseId(request.getId());
        UUID runId = id == null ? null : taskRuns.findWorkflowRunId(id).orElse(null);
        WorkflowRun run = runId == null ? null : workflowRuns.findByIdForUpdate(runId).orElse(null);
        if (run == null) {
            return answer(404, "task run not found");
        }
        try {
            authorization.require(request.getUsername(), Action.MANAGE_ACCESS, ResourceRef.workflowRun(runId));
        } catch (AuthorizationException e) {
            return answer(e.statusCode(), e.getMessage());
        }
        TaskRun taskRun = taskRuns.findById(id).orElseThrow();
        if (!isRetryable(taskRun)) {
            return answer(409, "this task cannot be retried now");
        }
        StateRun state = taskRun.getCurrentStateRun();
        if (state.getStateDefinition().getInternalState() == ORKA_INTERNAL_STATE.WAITING_FOR_INPUT) {
            state.setPreviousInput(state.getInput());
            state.setInput(null);
        }
        state.setStatus(StateRunStatus.ACTIVE);
        state.setEnteredAt(Instant.now());
        state.setExitedAt(null);
        state.setAnsweredAt(null);
        state.setInputProvidedAt(null);
        state.setOutput(null);
        taskRun.setStatus(TaskRunStatus.RUNNING);
        taskRun.setCompletedAt(null);
        run.setStatus(WorkflowRunStatus.RUNNING);
        run.setStatusReason(null);
        run.setCompletedAt(null);
        // Conditions on the failure hold no longer. Should it fail again, that is news.
        run.getTaskRuns().stream().flatMap(task -> task.getStateRuns().stream())
                .filter(other -> other.getEnteredAt() != null).forEach(other -> other.setConditionMet(null));
        events.save(RunEvent.of(RunEvent.Kind.TASK_RETRIED, state, request.getUsername(), null));
        AfterCommit.run(() -> publisher.publishStateActivated(state.getId()));
        return answer(200, "");
    }

    /** Someone may be away, or the wrong person been named. Whoever is new is told when the task waits for them. */
    public RunActionResponse assign(AssignTaskRequest request) {
        UUID id = TaskRunService.parseId(request.getId());
        UUID runId = id == null ? null : taskRuns.findWorkflowRunId(id).orElse(null);
        WorkflowRun run = runId == null ? null : workflowRuns.findByIdForUpdate(runId).orElse(null);
        if (run == null) {
            return answer(404, "task run not found");
        }
        try {
            authorization.require(request.getUsername(), Action.MANAGE_ACCESS, ResourceRef.workflowRun(runId));
        } catch (AuthorizationException e) {
            return answer(e.statusCode(), e.getMessage());
        }
        if (isOver(run)) {
            return answer(409, "this workflow has already ended");
        }
        Set<String> wanted = new LinkedHashSet<>(request.getAssigneesList());
        for (String username : wanted) {
            if (users.findByUsername(username).isEmpty()) {
                return answer(400, "nobody is called \"" + username + "\"");
            }
        }
        TaskRun taskRun = taskRuns.findById(id).orElseThrow();
        taskRun.getAuthorizations().removeIf(grant -> grant.getAuthRole() == TASK_RUN_AUTH_ROLE.ASSIGNEE && !wanted.contains(grant.getUsername()));
        Set<String> held = new HashSet<>(assignees(taskRun));
        for (String username : wanted) {
            if (held.add(username)) {
                TaskRunAuthorization grant = new TaskRunAuthorization();
                grant.setTaskRun(taskRun);
                grant.setUsername(username);
                grant.setAuthRole(TASK_RUN_AUTH_ROLE.ASSIGNEE);
                taskRun.getAuthorizations().add(grant);
            }
        }
        RunEvent event = RunEvent.of(RunEvent.Kind.ASSIGNED, run, request.getUsername(), wanted.isEmpty() ? "To nobody" : "To " + String.join(", ", wanted));
        event.setTaskRunId(id);
        event.setTaskName(taskRun.getTaskDefinitionName());
        events.save(event);
        StateRun current = taskRun.getCurrentStateRun();
        if (current != null && current.getAnsweredAt() == null && current.getStateDefinition().getInternalState() == ORKA_INTERNAL_STATE.WAITING_FOR_INPUT) {
            // NotificationManager tells everyone who was not told yet.
            AfterCommit.run(() -> publisher.publishStateActivated(current.getId()));
        }
        return answer(200, "");
    }

    static List<String> assignees(TaskRun taskRun) {
        return taskRun.getAuthorizations() == null ? List.of() : taskRun.getAuthorizations().stream()
                .filter(grant -> grant.getAuthRole() == TASK_RUN_AUTH_ROLE.ASSIGNEE).map(TaskRunAuthorization::getUsername).distinct().toList();
    }

    /** True when the task halted in a state that a script or a person can do again. */
    static boolean isRetryable(TaskRun taskRun) {
        WorkflowRun run = taskRun.getWorkflowRun();
        StateRun current = taskRun.getCurrentStateRun();
        if (run == null || current == null || current.getStateDefinition() == null
                || run.getStatus() != WorkflowRunStatus.FAILED && run.getStatus() != WorkflowRunStatus.RUNNING) {
            return false;
        }
        StateDefinition definition = current.getStateDefinition();
        boolean asks = definition.getInternalState() == ORKA_INTERNAL_STATE.WAITING_FOR_INPUT;
        boolean halted = current.getStatus() == StateRunStatus.FAILED
                || run.getStatus() == WorkflowRunStatus.FAILED && current.getAnsweredAt() != null && current.getStatus() == StateRunStatus.ACTIVE;
        return halted && (asks || definition.getScriptDefinition() != null);
    }

    @Transactional(readOnly = true)
    public TaskRunLogs logs(RunActionRequest request) {
        UUID id = TaskRunService.parseId(request.getId());
        if (id == null) {
            return TaskRunLogs.newBuilder().setHttpResponse(http(404, "task run not found")).build();
        }
        try {
            authorization.require(request.getUsername(), Action.VIEW, ResourceRef.taskRun(id));
        } catch (AuthorizationException e) {
            return TaskRunLogs.newBuilder().setHttpResponse(http(e.statusCode(), e.getMessage())).build();
        }
        List<ScriptAttemptDTO> attempts = scripts.findByStateRun_TaskRun_IdOrderByStartedAt(id).stream().map(RunControlService::attempt).toList();
        return TaskRunLogs.newBuilder().addAllAttempts(attempts).setHttpResponse(http(200, "")).build();
    }

    private static ScriptAttemptDTO attempt(ScriptExecution execution) {
        return ScriptAttemptDTO.newBuilder()
                .setStateName(execution.getStateRun().getStateDefinition().getName())
                .setAttempt(Objects.requireNonNullElse(execution.getAttemptNumber(), 1))
                .setRunning(execution.isRunning())
                .setStartedAt(Objects.toString(execution.getStartedAt(), ""))
                .setCompletedAt(Objects.toString(execution.getCompletedAt(), ""))
                .setExitCode(Objects.requireNonNullElse(execution.getExitCode(), 0))
                .setStdout(tail(execution.getStdout()))
                .setStderr(tail(execution.getStderr()))
                .setError(Objects.toString(execution.getError(), ""))
                .build();
    }

    /** The end of a long log is what matters, and gRPC refuses messages over 4 MB. */
    private static String tail(String text) {
        int limit = 200_000;
        return text == null ? "" : text.length() <= limit ? text : "[the beginning is left out]\n" + text.substring(text.length() - limit);
    }

    static boolean isOver(WorkflowRun run) {
        return run.getStatus() == WorkflowRunStatus.COMPLETED || run.getStatus() == WorkflowRunStatus.FAILED || run.getStatus() == WorkflowRunStatus.CANCELLED;
    }

    private static ProtoHttpResponse http(int status, String error) {
        return ProtoHttpResponse.newBuilder().setStatusCode(status).setError(error).build();
    }

    private static RunActionResponse answer(int status, String error) {
        return RunActionResponse.newBuilder().setHttpResponse(http(status, error)).build();
    }
}
