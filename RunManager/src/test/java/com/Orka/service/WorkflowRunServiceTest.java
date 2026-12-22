package com.Orka.service;

import com.Orka.ENUM.AuthEnums.WORKFLOW_RUN_AUTH_ROLE;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.apiContract.generated.*;
import com.Orka.authorization.Action;
import com.Orka.authorization.AuthorizationException;
import com.Orka.authorization.AuthorizationService;
import com.Orka.authorization.ResourceRef;
import com.Orka.authorization.ResourceType;
import com.Orka.entities.definition.TaskDefinition;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.repository.WorkflowDefinitionRepository;
import com.Orka.repository.WorkflowRunRepository;
import com.Orka.service.publisher.WorkflowEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WorkflowRunServiceTest {

    private final WorkflowDefinitionRepository definitions = mock(WorkflowDefinitionRepository.class);
    private final WorkflowRunRepository runs = mock(WorkflowRunRepository.class);
    private final TaskRunService taskRunService = mock(TaskRunService.class);
    private final WorkflowEventPublisher publisher = mock(WorkflowEventPublisher.class);
    private final AuthorizationService authorization = mock(AuthorizationService.class);
    private final com.Orka.repository.WorkflowSettingsRepository settings = mock(com.Orka.repository.WorkflowSettingsRepository.class);
    private final WorkflowRunService service = new WorkflowRunService(definitions, runs, taskRunService, publisher, authorization,
            settings, mock(com.Orka.repository.RunEventRepository.class));

    private WorkflowDefinition definition;

    @BeforeEach
    void setUp() {
        TaskDefinition task = new TaskDefinition();
        task.setId(UUID.randomUUID());
        task.setName("approval-task");
        task.setStates(new ArrayList<>());
        definition = new WorkflowDefinition();
        definition.setId(UUID.randomUUID());
        definition.setName("approval");
        definition.setTasks(new ArrayList<>(List.of(task)));
        definition.setVariableDefinitions(new ArrayList<>());
        when(definitions.findById(definition.getId())).thenReturn(Optional.of(definition));
        when(runs.save(any())).thenAnswer(inv -> {
            WorkflowRun run = inv.getArgument(0);
            run.setId(UUID.randomUUID());
            return run;
        });
    }

    private StartWorkflowRunRequest start(String definitionId, String taskName) {
        StartWorkflowRunRequest.Builder builder = StartWorkflowRunRequest.newBuilder().setId(definitionId).setUsername("bob");
        if (taskName != null) {
            builder.addTaskRunAuthorization(TotalAuthForOneTaskRun.newBuilder().setName(taskName)
                    .addTaskRunAuthorizations(TaskRunAuthorization.newBuilder().setUsername("dave").setAuthRole(TaskRunAuthRole.TASK_RUN_ASSIGNEE)));
        }
        return builder.build();
    }

    private void deny(AuthorizationException.Reason reason) {
        doThrow(new AuthorizationException(reason, "denied"))
                .when(authorization).require("bob", Action.START_RUN, ResourceRef.workflowDefinition(definition.getId()));
    }

    @Test
    void startWithoutAnyAccessIs404AndHasNoSideEffects() {
        deny(AuthorizationException.Reason.NOT_FOUND);

        StartWorkflowRunResponse response = service.startWorkflowRun(start(definition.getId().toString(), null));

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(404);
        verify(runs, never()).save(any());
        verify(publisher, never()).publish_workflow_created_event(any());
    }

    @Test
    void startWithViewOnlyIs403() {
        deny(AuthorizationException.Reason.FORBIDDEN);

        assertThat(service.startWorkflowRun(start(definition.getId().toString(), null)).getHttpResponse().getStatusCode())
                .isEqualTo(403);
    }

    @Test
    void startWithMalformedDefinitionIdIs404() {
        StartWorkflowRunResponse response = service.startWorkflowRun(start("nope", null));

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(404);
        verify(runs, never()).save(any());
    }

    @Test
    void startWithUnknownTaskNameIs400AndSavesNothing() {
        StartWorkflowRunResponse response = service.startWorkflowRun(start(definition.getId().toString(), "nope"));

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(400);
        assertThat(response.getError()).contains("nope");
        verify(runs, never()).save(any());
        verify(publisher, never()).publish_workflow_created_event(any());
    }

    @Test
    void successfulStartSavesPublishesAndMakesStarterManager() {
        StartWorkflowRunResponse response = service.startWorkflowRun(start(definition.getId().toString(), "approval-task"));

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(200);
        assertThat(response.getId()).isNotBlank();
        verify(publisher, times(1)).publish_workflow_created_event(UUID.fromString(response.getId()));
        verify(runs).save(argThat(run -> run.getAuthorizations().stream()
                .anyMatch(a -> a.getUsername().equals("bob") && a.getAuthRole() == WORKFLOW_RUN_AUTH_ROLE.MANAGER)));
    }

    @Test
    void insideATransactionTheCreatedEventIsPublishedOnlyAfterCommit() {
        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
        try {
            StartWorkflowRunResponse response = service.startWorkflowRun(start(definition.getId().toString(), "approval-task"));

            // Consumers (Automata, NotificationManager) load the run by id: it must be committed first.
            verify(publisher, never()).publish_workflow_created_event(any());

            org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations()
                    .forEach(org.springframework.transaction.support.TransactionSynchronization::afterCommit);
            verify(publisher, times(1)).publish_workflow_created_event(UUID.fromString(response.getId()));
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void getWorkflowRunByIdForDefinitionViewerIs404() {
        UUID runId = UUID.randomUUID();
        doThrow(new AuthorizationException(AuthorizationException.Reason.NOT_FOUND, "no"))
                .when(authorization).require("alice", Action.VIEW, ResourceRef.workflowRun(runId));

        GetSingleWorkflowRunResponse response = service.getWorkflowRunById(
                GetSingleWorkflowRunRequest.newBuilder().setId(runId.toString()).build(), "alice");

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(404);
        assertThat(response.hasWorkflowRun()).isFalse();
    }

    @Test
    void getAllWorkflowRunsReturnsOnlyVisibleRuns() {
        WorkflowRun visible = run();
        WorkflowRun hidden = run();
        List<UUID> ids = List.of(visible.getId(), hidden.getId());
        when(runs.findListed("bob", null, null, WorkflowRunService.LISTED)).thenReturn(ids);
        when(runs.findAllById(ids)).thenReturn(List.of(visible, hidden));
        when(authorization.filterVisible(eq("bob"), eq(ResourceType.WORKFLOW_RUN), eq(List.of(visible, hidden)), any()))
                .thenReturn(List.of(visible));

        assertThat(service.getAllWorkflowRuns(GetAllWorkflowRunsRequest.newBuilder().setUsername("bob").build()).getWorkflowRunsList())
                .extracting(WorkflowRunDTO::getId).containsExactly(visible.getId().toString());
    }

    @Test
    void runGrantListsOnlyForManageAccess() {
        WorkflowRun run = run();
        when(authorization.can("bob", Action.MANAGE_ACCESS, ResourceRef.workflowRun(run.getId()))).thenReturn(true);

        assertThat(service.toWorkflowRunDTO(run, "carol").getAuthorizationsList()).isEmpty();
        assertThat(service.toWorkflowRunDTO(run, "bob").getAuthorizationsList())
                .extracting(WorkflowRunAuthorization::getUsername, WorkflowRunAuthorization::getAuthRole)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("bob", WorkflowRunAuthRole.WORKFLOW_RUN_MANAGER));
    }

    private WorkflowRun run() {
        WorkflowRun run = new WorkflowRun();
        run.setId(UUID.randomUUID());
        run.setWorkflowDefinition(definition);
        run.setStatus(WorkflowRunStatus.values()[0]);
        run.setStartedAt(Instant.now());
        run.setTaskRuns(new ArrayList<>());
        run.setAuthorizations(new ArrayList<>(List.of(com.Orka.entities.authorization.WorkflowRunAuthorization.builder()
                .username("bob").authRole(WORKFLOW_RUN_AUTH_ROLE.MANAGER).workflowRun(run).build())));
        return run;
    }

    @Test
    void aPausedWorkflowCannotBeStarted() {
        definition.setCreatorName("ann");
        com.Orka.entities.definition.WorkflowSettings paused = new com.Orka.entities.definition.WorkflowSettings("ann", "approval");
        paused.setPaused(true);
        when(settings.findByCreatorNameAndName("ann", "approval")).thenReturn(Optional.of(paused));

        assertThat(service.startWorkflowRun(start(definition.getId().toString(), null)).getHttpResponse().getStatusCode()).isEqualTo(409);
        verify(runs, never()).save(any());
    }

    @Test
    void aRunCanBeStartedWithOtherValuesForItsVariables() {
        com.Orka.internal.VariableDefinition limit = com.Orka.internal.VariableDefinition.builder().name("limit").type(com.Orka.ENUM.typeEnums.VariableType.INTEGER)
                .defaultValue(com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.numberNode(5)).build();
        definition.setVariableDefinitions(new ArrayList<>(List.of(limit)));
        StartWorkflowRunRequest request = start(definition.getId().toString(), null);

        var ten = com.google.protobuf.Value.newBuilder().setNumberValue(10).build();
        assertThat(service.startWorkflowRun(request.toBuilder().putVariables("limit", ten).build()).getHttpResponse().getStatusCode()).isEqualTo(200);
        verify(runs).save(argThat(run -> run.getVariables().getFirst().getValue().asInt() == 10));

        var text = com.google.protobuf.Value.newBuilder().setStringValue("ten").build();
        assertThat(service.startWorkflowRun(request.toBuilder().putVariables("limit", text).build()).getHttpResponse().getStatusCode()).isEqualTo(400);
        assertThat(service.startWorkflowRun(request.toBuilder().putVariables("nope", ten).build()).getError()).contains("nope");
    }

    @Test
    void aProgramCanAskForTheNewestVersionWithTheIdOfAnOldOne() {
        WorkflowDefinition newer = new WorkflowDefinition();
        newer.setId(UUID.randomUUID());
        newer.setName(definition.getName());
        newer.setTasks(new ArrayList<>());
        newer.setVariableDefinitions(new ArrayList<>());
        when(definitions.findById(newer.getId())).thenReturn(Optional.of(newer));
        when(definitions.findVersions(any(), any())).thenReturn(List.of(newer, definition));

        service.startWorkflowRun(start(definition.getId().toString(), null).toBuilder().setNewest(true).build());

        verify(authorization).require(any(), eq(Action.START_RUN), eq(ResourceRef.workflowDefinition(newer.getId())));
        verify(runs).save(argThat(run -> run.getWorkflowDefinition() == newer));
    }
}
