package com.Orka.service;

import com.Orka.ENUM.status.StateRunStatus;
import com.Orka.ENUM.status.TaskRunStatus;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE;
import com.Orka.apiContract.generated.RunActionRequest;
import com.Orka.authorization.AuthorizationException;
import com.Orka.authorization.AuthorizationService;
import com.Orka.entities.definition.ScriptDefinition;
import com.Orka.entities.definition.StateDefinition;
import com.Orka.entities.runtime.*;
import com.Orka.repository.RunEventRepository;
import com.Orka.repository.ScriptExecutionRepository;
import com.Orka.repository.TaskRunRepository;
import com.Orka.repository.WorkflowRunRepository;
import com.Orka.service.publisher.TaskRunEventPublisher;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RunControlServiceTest {
    private final WorkflowRunRepository runs = mock(WorkflowRunRepository.class);
    private final TaskRunRepository tasks = mock(TaskRunRepository.class);
    private final AuthorizationService authorization = mock(AuthorizationService.class);
    private final TaskRunEventPublisher publisher = mock(TaskRunEventPublisher.class);
    private final com.Orka.repository.UserRepository users = mock(com.Orka.repository.UserRepository.class);
    private final RunControlService service = new RunControlService(runs, tasks, mock(ScriptExecutionRepository.class), mock(RunEventRepository.class), authorization, publisher, users);

    private final WorkflowRun run = new WorkflowRun();
    private final TaskRun task = new TaskRun();
    private final StateRun state = new StateRun();

    @BeforeEach
    void setUp() {
        StateDefinition definition = new StateDefinition();
        definition.setName("Fetch");
        definition.setScriptDefinition(new ScriptDefinition());
        state.setId(UUID.randomUUID());
        state.setStateDefinition(definition);
        state.setTaskRun(task);
        state.setStatus(StateRunStatus.FAILED);
        state.setEnteredAt(Instant.EPOCH);
        state.setAnsweredAt(Instant.now());
        task.setId(UUID.randomUUID());
        task.setWorkflowRun(run);
        task.setCurrentStateRun(state);
        task.setStateRuns(List.of(state));
        task.setStatus(TaskRunStatus.FAILED);
        run.setId(UUID.randomUUID());
        run.setTaskRuns(List.of(task));
        run.setStatus(WorkflowRunStatus.FAILED);
        run.setStatusReason("stopped");
        run.setCompletedAt(Instant.now());
        when(runs.findByIdForUpdate(run.getId())).thenReturn(Optional.of(run));
        when(tasks.findWorkflowRunId(task.getId())).thenReturn(Optional.of(run.getId()));
        when(tasks.findById(task.getId())).thenReturn(Optional.of(task));
    }

    private static RunActionRequest by(UUID id) {
        return RunActionRequest.newBuilder().setId(id.toString()).setUsername("ann").build();
    }

    @Test
    void aFailedScriptRunsAgainAndItsRunGoesOn() {
        assertThat(service.retry(by(task.getId())).getHttpResponse().getStatusCode()).isEqualTo(200);

        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.RUNNING);
        assertThat(run.getStatusReason()).isNull();
        assertThat(run.getCompletedAt()).isNull();
        assertThat(task.getStatus()).isEqualTo(TaskRunStatus.RUNNING);
        assertThat(state.getStatus()).isEqualTo(StateRunStatus.ACTIVE);
        assertThat(state.getAnsweredAt()).isNull();
        // ScriptExecutor starts a script once per visit, so this must be a new one.
        assertThat(state.getEnteredAt()).isAfter(Instant.EPOCH);
        verify(publisher).publishStateActivated(state.getId());
    }

    @Test
    void someoneWhoseAnswerLedNowhereIsAskedAgain() {
        state.getStateDefinition().setScriptDefinition(null);
        state.getStateDefinition().setInternalState(ORKA_INTERNAL_STATE.WAITING_FOR_INPUT);
        state.setStatus(StateRunStatus.ACTIVE);
        state.setInput(JsonNodeFactory.instance.objectNode().put("ok", false));

        assertThat(service.retry(by(task.getId())).getHttpResponse().getStatusCode()).isEqualTo(200);

        assertThat(state.getInput()).isNull();
        assertThat(state.getPreviousInput().get("ok").asBoolean()).isFalse();
    }

    @Test
    void aTaskThatIsStillWorkingCannotBeRetried() {
        run.setStatus(WorkflowRunStatus.RUNNING);
        state.setStatus(StateRunStatus.ACTIVE);
        state.setAnsweredAt(null);
        assertThat(service.retry(by(task.getId())).getHttpResponse().getStatusCode()).isEqualTo(409);
        verifyNoInteractions(publisher);
    }

    @Test
    void cancellingEndsTheRunAndItsTasksOnce() {
        run.setStatus(WorkflowRunStatus.RUNNING);
        task.setStatus(TaskRunStatus.RUNNING);
        assertThat(service.cancel(by(run.getId())).getHttpResponse().getStatusCode()).isEqualTo(200);
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.CANCELLED);
        assertThat(run.getStatusReason()).contains("ann");
        assertThat(task.getStatus()).isEqualTo(TaskRunStatus.CANCELLED);
        assertThat(service.cancel(by(run.getId())).getHttpResponse().getStatusCode()).isEqualTo(409);
        verify(publisher, times(1)).publishWorkflowFinished(run.getId());
    }

    @Test
    void onlyAManagerOfTheRunMayDoEither() {
        doThrow(new AuthorizationException(AuthorizationException.Reason.FORBIDDEN, "no")).when(authorization).require(eq("ann"), any(), any());
        assertThat(service.cancel(by(run.getId())).getHttpResponse().getStatusCode()).isEqualTo(403);
        assertThat(service.retry(by(task.getId())).getHttpResponse().getStatusCode()).isEqualTo(403);
        assertThat(run.getStatus()).isEqualTo(WorkflowRunStatus.FAILED);
    }

    @Test
    void aTaskGoesToOtherPeopleWhoAreThenTold() {
        when(users.findByUsername(argThat(name -> name != null && !name.equals("nobody")))).thenReturn(Optional.of(new com.Orka.user.User()));
        run.setStatus(WorkflowRunStatus.RUNNING);
        state.setAnsweredAt(null);
        state.getStateDefinition().setInternalState(ORKA_INTERNAL_STATE.WAITING_FOR_INPUT);
        var viewer = new com.Orka.entities.authorization.TaskRunAuthorization(null, task, "vera", com.Orka.ENUM.AuthEnums.TASK_RUN_AUTH_ROLE.VIEWER);
        var before = new com.Orka.entities.authorization.TaskRunAuthorization(null, task, "bob", com.Orka.ENUM.AuthEnums.TASK_RUN_AUTH_ROLE.ASSIGNEE);
        task.setAuthorizations(new java.util.ArrayList<>(List.of(viewer, before)));
        var request = com.Orka.apiContract.generated.AssignTaskRequest.newBuilder().setId(task.getId().toString()).setUsername("ann");

        assertThat(service.assign(request.clone().addAssignees("nobody").build()).getHttpResponse().getStatusCode()).isEqualTo(400);
        assertThat(RunControlService.assignees(task)).containsExactly("bob");

        assertThat(service.assign(request.addAssignees("carl").addAssignees("carl").build()).getHttpResponse().getStatusCode()).isEqualTo(200);
        assertThat(RunControlService.assignees(task)).containsExactly("carl");
        assertThat(task.getAuthorizations()).contains(viewer);
        verify(publisher).publishStateActivated(state.getId());
    }
}
