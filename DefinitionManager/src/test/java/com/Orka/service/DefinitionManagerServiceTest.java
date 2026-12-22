package com.Orka.service;

import com.Orka.apiContract.generated.CreateWorkflowDefinitionRequest;
import com.Orka.apiContract.generated.CreateWorkflowDefinitionResponse;
import com.Orka.apiContract.generated.GetAllWorkflowDefinitionsResponse;
import com.Orka.apiContract.generated.WorkflowDefinitionAuthRole;
import com.Orka.authorization.Action;
import com.Orka.authorization.AuthorizationService;
import com.Orka.authorization.ResourceRef;
import com.Orka.authorization.ResourceType;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.publisher.KafkaPublisher;
import com.Orka.repository.WorkflowDefinitionRepository;
import com.Orka.testutil.TestFixtures;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DefinitionManagerServiceTest {

    @Mock
    private WorkflowDefinitionRepository workflowDefinitionRepository;

    @Mock
    private KafkaPublisher kafkaPublisher;

    @Mock
    private AuthorizationService authorizationService;

    @Mock
    private com.Orka.repository.UserRepository users;

    @Mock
    private com.Orka.repository.WorkflowSettingsRepository settings;

    @InjectMocks
    private DefinitionManagerService definitionManagerService;

    private CreateWorkflowDefinitionRequest validRequest;

    @BeforeEach
    void setUp() {
        validRequest = TestFixtures.minimalWorkflowRequest();
    }

    @Test
    void createWorkflowDefinition_answersOnlyAfterCommit() {
        CapturingObserver<CreateWorkflowDefinitionResponse> observer = new CapturingObserver<>();
        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
        try {
            definitionManagerService.createWorkflowDefinition(validRequest, observer);
            assertNull(observer.response);
            verify(kafkaPublisher, never()).publish_workflowDefinitionStarted(any());
            org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations().forEach(org.springframework.transaction.support.TransactionSynchronization::afterCommit);
            assertNotNull(observer.response);
            assertTrue(observer.completed);
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void createWorkflowDefinition_success() {
        CapturingObserver<CreateWorkflowDefinitionResponse> observer = new CapturingObserver<>();

        definitionManagerService.createWorkflowDefinition(validRequest, observer);

        ArgumentCaptor<WorkflowDefinition> savedCaptor = ArgumentCaptor.forClass(WorkflowDefinition.class);
        verify(workflowDefinitionRepository).save(savedCaptor.capture());
        verify(kafkaPublisher).publish_workflowDefinitionStarted(savedCaptor.getValue().getId());

        assertFalse(observer.completedWithError);
        assertNotNull(observer.response);
        assertEquals(savedCaptor.getValue().getId().toString(), observer.response.getWorkflowDefinitionId());
        assertTrue(observer.completed);
    }

    @Test
    void publishingAgainMakesTheNextVersionWhateverNumberWasSent() {
        WorkflowDefinition earlier = TestFixtures.persistedWorkflowDefinition();
        earlier.setVersion(7);
        when(workflowDefinitionRepository.findVersions(any(), any())).thenReturn(List.of(earlier));
        ArgumentCaptor<WorkflowDefinition> saved = ArgumentCaptor.forClass(WorkflowDefinition.class);

        definitionManagerService.createWorkflowDefinition(validRequest, new CapturingObserver<>());
        definitionManagerService.createWorkflowDefinition(validRequest.toBuilder().setVersion(20).build(), new CapturingObserver<>());

        verify(workflowDefinitionRepository, times(2)).save(saved.capture());
        assertEquals(List.of(8, 20), saved.getAllValues().stream().map(WorkflowDefinition::getVersion).toList());
    }

    @Test
    void createWorkflowDefinition_onError_sendsInternalStatus() {
        when(workflowDefinitionRepository.save(any())).thenThrow(new RuntimeException("db down"));
        CapturingObserver<CreateWorkflowDefinitionResponse> observer = new CapturingObserver<>();

        definitionManagerService.createWorkflowDefinition(validRequest, observer);

        assertTrue(observer.completedWithError);
        assertInstanceOf(StatusRuntimeException.class, observer.error);
        assertEquals(Status.Code.INTERNAL, ((StatusRuntimeException) observer.error).getStatus().getCode());
        assertEquals("db down", ((StatusRuntimeException) observer.error).getStatus().getDescription());
        verify(kafkaPublisher, never()).publish_workflowDefinitionStarted(any());
    }

    @Test
    void createWorkflowDefinition_usesRequestUsernameAsCreator() {
        CapturingObserver<CreateWorkflowDefinitionResponse> observer = new CapturingObserver<>();

        definitionManagerService.createWorkflowDefinition(
                validRequest.toBuilder().setUsername("alice").setCreatorName("mallory").build(), observer);

        ArgumentCaptor<WorkflowDefinition> savedCaptor = ArgumentCaptor.forClass(WorkflowDefinition.class);
        verify(workflowDefinitionRepository).save(savedCaptor.capture());
        assertEquals("alice", savedCaptor.getValue().getCreatorName());
    }

    @Test
    void createWorkflowDefinition_withoutUsernameIsInvalidArgument() {
        CapturingObserver<CreateWorkflowDefinitionResponse> observer = new CapturingObserver<>();

        definitionManagerService.createWorkflowDefinition(validRequest.toBuilder().clearUsername().build(), observer);

        assertEquals(Status.Code.INVALID_ARGUMENT, ((StatusRuntimeException) observer.error).getStatus().getCode());
        verify(workflowDefinitionRepository, never()).save(any());
    }

    @Test
    void createWorkflowDefinition_withUnspecifiedRoleIsInvalidArgument() {
        CapturingObserver<CreateWorkflowDefinitionResponse> observer = new CapturingObserver<>();
        CreateWorkflowDefinitionRequest request = validRequest.toBuilder()
                .clearAuthorizations()
                .addAuthorizations(com.Orka.apiContract.generated.WorkflowDefinitionAuthorization.newBuilder()
                        .setUsername("bob").setAuthorization(WorkflowDefinitionAuthRole.WORKFLOW_UNSPECIFIED))
                .build();

        definitionManagerService.createWorkflowDefinition(request, observer);

        assertTrue(observer.completedWithError);
        assertEquals(Status.Code.INVALID_ARGUMENT, ((StatusRuntimeException) observer.error).getStatus().getCode());
        verify(workflowDefinitionRepository, never()).save(any());
        verify(kafkaPublisher, never()).publish_workflowDefinitionStarted(any());
    }

    @Test
    void getAllWorkflowDefinitions_returnsOnlyVisibleWithoutGrantsForViewer() {
        WorkflowDefinition workflow = TestFixtures.persistedWorkflowDefinition();
        WorkflowDefinition hidden = TestFixtures.persistedWorkflowDefinition();
        when(workflowDefinitionRepository.findVisibleCandidates("viewer")).thenReturn(List.of(workflow, hidden));
        when(authorizationService.filterVisible(eq("viewer"), eq(ResourceType.WORKFLOW_DEFINITION), eq(List.of(workflow, hidden)), any()))
                .thenReturn(List.of(workflow));
        CapturingObserver<GetAllWorkflowDefinitionsResponse> observer = new CapturingObserver<>();

        definitionManagerService.getAllWorkflowDefinitions(observer, "viewer");

        assertFalse(observer.completedWithError);
        assertTrue(observer.completed);
        assertEquals(1, observer.response.getWorkflowDefinitionsCount());
        assertEquals(workflow.getId().toString(), observer.response.getWorkflowDefinitions(0).getId());
        assertEquals(workflow.getName(), observer.response.getWorkflowDefinitions(0).getName());
        assertEquals(0, observer.response.getWorkflowDefinitions(0).getAuthorizationsCount());
    }

    @Test
    void getAllWorkflowDefinitions_showsMappedGrantsToManagers() {
        WorkflowDefinition workflow = TestFixtures.persistedWorkflowDefinition();
        when(workflowDefinitionRepository.findVisibleCandidates("creator")).thenReturn(List.of(workflow));
        when(authorizationService.filterVisible(eq("creator"), any(), any(), any())).thenReturn(List.of(workflow));
        when(authorizationService.actions("creator", ResourceRef.workflowDefinition(workflow.getId()))).thenReturn(java.util.Set.of(Action.VIEW, Action.START_RUN, Action.MANAGE_ACCESS));
        CapturingObserver<GetAllWorkflowDefinitionsResponse> observer = new CapturingObserver<>();

        definitionManagerService.getAllWorkflowDefinitions(observer, "creator");

        var grant = observer.response.getWorkflowDefinitions(0).getAuthorizations(0);
        assertEquals("viewer", grant.getUsername());
        assertEquals(WorkflowDefinitionAuthRole.WORKFLOW_DEFINITION_VIEWER, grant.getAuthorization());
    }

    @Test
    void getAllWorkflowDefinitions_emptyList() {
        when(workflowDefinitionRepository.findVisibleCandidates("nobody")).thenReturn(List.of());
        CapturingObserver<GetAllWorkflowDefinitionsResponse> observer = new CapturingObserver<>();

        definitionManagerService.getAllWorkflowDefinitions(observer, "nobody");

        assertTrue(observer.completed);
        assertEquals(0, observer.response.getWorkflowDefinitionsCount());
    }

    private static class CapturingObserver<T> implements StreamObserver<T> {
        private T response;
        private Throwable error;
        private boolean completed;
        private boolean completedWithError;

        @Override
        public void onNext(T value) {
            this.response = value;
        }

        @Override
        public void onError(Throwable t) {
            this.error = t;
            this.completedWithError = true;
        }

        @Override
        public void onCompleted() {
            this.completed = true;
        }
    }

    @Test
    void aDefinitionCanBeOpenedAgainExactlyAsItWasSubmitted() throws Exception {
        definitionManagerService.createWorkflowDefinition(validRequest.toBuilder().setUsername("alice").build(), new CapturingObserver<>());
        ArgumentCaptor<WorkflowDefinition> saved = ArgumentCaptor.forClass(WorkflowDefinition.class);
        verify(workflowDefinitionRepository).save(saved.capture());
        WorkflowDefinition definition = saved.getValue();
        if (definition.getId() == null) definition.setId(UUID.randomUUID());
        when(workflowDefinitionRepository.findById(definition.getId())).thenReturn(java.util.Optional.of(definition));
        when(authorizationService.actions(eq("alice"), any())).thenReturn(java.util.Set.of(Action.VIEW, Action.MANAGE_ACCESS));

        var response = definitionManagerService.getWorkflowDefinition(com.Orka.apiContract.generated.GetWorkflowDefinitionRequest.newBuilder()
                .setId(definition.getId().toString()).setUsername("alice").build());

        var opened = CreateWorkflowDefinitionRequest.newBuilder();
        com.google.protobuf.util.JsonFormat.parser().merge(response.getSource(), opened);
        assertEquals(validRequest.toBuilder().clearUsername().clearCreatorName().build(), opened.build());
        assertTrue(response.getDefinition().getOpenable());
    }

    @Test
    void onlyManagersSeeInTheSourceWhoHasAccess() throws Exception {
        WorkflowDefinition workflow = TestFixtures.persistedWorkflowDefinition();
        workflow.setSource("""
                {"name":"w","authorizations":[{"username":"secret"}],"taskDefinitions":[{"name":"t","authorizations":[{"username":"secret"}]}],
                 "drawing":"{\\"name\\":\\"w\\",\\"grants\\":[{\\"username\\":\\"secret\\"}],\\"tasks\\":[{\\"name\\":\\"t\\",\\"grants\\":[{\\"username\\":\\"secret\\"}]}]}"}""");
        when(workflowDefinitionRepository.findById(workflow.getId())).thenReturn(java.util.Optional.of(workflow));
        when(settings.findByCreatorNameAndName(any(), any())).thenReturn(java.util.Optional.empty());
        when(authorizationService.actions(eq("viewer"), any())).thenReturn(java.util.Set.of(Action.VIEW));
        when(authorizationService.actions(eq("ann"), any())).thenReturn(java.util.Set.of(Action.VIEW, Action.MANAGE_ACCESS));
        var request = com.Orka.apiContract.generated.GetWorkflowDefinitionRequest.newBuilder().setId(workflow.getId().toString());

        String shown = definitionManagerService.getWorkflowDefinition(request.setUsername("viewer").build()).getSource();
        assertFalse(shown.contains("secret"), shown);
        var drawing = new com.fasterxml.jackson.databind.ObjectMapper().readTree(new com.fasterxml.jackson.databind.ObjectMapper().readTree(shown).get("drawing").asText());
        assertEquals("t", drawing.get("tasks").get(0).get("name").asText());
        assertTrue(drawing.get("grants").isEmpty());

        // Managers see who has access now, not who had when it was published.
        String forManagers = definitionManagerService.getWorkflowDefinition(request.setUsername("ann").build()).getSource();
        assertTrue(forManagers.contains("viewer") && forManagers.contains("WORKFLOW_DEFINITION_VIEWER"), forManagers);
    }

    @Test
    void sharingAppliesToAllVersionsAndOnlyToPeopleWhoExist() {
        WorkflowDefinition newer = TestFixtures.persistedWorkflowDefinition(), older = TestFixtures.persistedWorkflowDefinition();
        newer.setAuthorizationList(new java.util.ArrayList<>(newer.getAuthorizationList()));
        older.setAuthorizationList(new java.util.ArrayList<>());
        when(workflowDefinitionRepository.findById(newer.getId())).thenReturn(java.util.Optional.of(newer));
        when(workflowDefinitionRepository.findVersions(any(), any())).thenReturn(List.of(newer, older));
        var schedule = new com.Orka.entities.definition.WorkflowSettings();
        schedule.setScheduledBy("carol");
        when(settings.findByCreatorNameAndName(any(), any())).thenReturn(java.util.Optional.of(schedule));
        when(users.findByUsername("bob")).thenReturn(java.util.Optional.of(new com.Orka.user.User()));
        when(users.findByUsername("bbo")).thenReturn(java.util.Optional.empty());
        var bob = com.Orka.apiContract.generated.WorkflowDefinitionAuthorization.newBuilder().setUsername("bob").setAuthorization(WorkflowDefinitionAuthRole.WORKFLOW_DEFINITION_CONFIGURATOR).build();
        var request = com.Orka.apiContract.generated.UpdateWorkflowAccessRequest.newBuilder().setId(newer.getId().toString()).setUsername("ann").addAuthorizations(bob);

        definitionManagerService.updateAccess(request.build());
        assertEquals(newer.getCreatorName(), schedule.getScheduledBy(), "carol may not start it any more");
        for (WorkflowDefinition version : List.of(newer, older)) {
            assertEquals(1, version.getAuthorizationList().size());
            assertEquals("bob", version.getAuthorizationList().getFirst().getUsername());
        }

        var refused = assertThrows(io.grpc.StatusRuntimeException.class, () -> definitionManagerService.updateAccess(request.addAuthorizations(bob.toBuilder().setUsername("bbo")).build()));
        assertEquals(io.grpc.Status.Code.INVALID_ARGUMENT, refused.getStatus().getCode());
        assertEquals("bob", newer.getAuthorizationList().getFirst().getUsername());
    }

    @Test
    void aScheduleBelongsToTheWorkflowAndRunsInTheNameOfWhoSetIt() {
        WorkflowDefinition workflow = TestFixtures.persistedWorkflowDefinition();
        when(workflowDefinitionRepository.findById(workflow.getId())).thenReturn(java.util.Optional.of(workflow));
        when(settings.findByCreatorNameAndName(any(), any())).thenReturn(java.util.Optional.empty());
        when(settings.findForUpdate(any(), any())).thenReturn(java.util.Optional.of(new com.Orka.entities.definition.WorkflowSettings(workflow.getCreatorName(), workflow.getName())));
        var request = com.Orka.apiContract.generated.UpdateWorkflowSettingsRequest.newBuilder().setId(workflow.getId().toString()).setUsername("ann");

        definitionManagerService.updateSettings(request.setCron("0 9 * * 1-5").setZone("Asia/Kolkata").build());

        var saved = org.mockito.ArgumentCaptor.forClass(com.Orka.entities.definition.WorkflowSettings.class);
        verify(settings).save(saved.capture());
        assertEquals("ann", saved.getValue().getScheduledBy());
        assertEquals(workflow.getName(), saved.getValue().getName());
        assertTrue(saved.getValue().getNextRunAt().isAfter(java.time.Instant.now()));

        var refused = assertThrows(io.grpc.StatusRuntimeException.class, () -> definitionManagerService.updateSettings(request.setCron("every day").build()));
        assertEquals(io.grpc.Status.Code.INVALID_ARGUMENT, refused.getStatus().getCode());
    }

    @Test
    void onlyAManagerMayPauseAWorkflow() {
        WorkflowDefinition workflow = TestFixtures.persistedWorkflowDefinition();
        doThrow(new com.Orka.authorization.AuthorizationException(com.Orka.authorization.AuthorizationException.Reason.FORBIDDEN, "no"))
                .when(authorizationService).require(eq("viewer"), eq(Action.MANAGE_ACCESS), any());
        var request = com.Orka.apiContract.generated.UpdateWorkflowSettingsRequest.newBuilder().setId(workflow.getId().toString()).setUsername("viewer").setPaused(true).build();
        var refused = assertThrows(io.grpc.StatusRuntimeException.class, () -> definitionManagerService.updateSettings(request));
        assertEquals(io.grpc.Status.Code.PERMISSION_DENIED, refused.getStatus().getCode());
        verify(settings, never()).save(any());
    }

    @Test
    void aDefinitionTheUserMayNotSeeIsReportedAsMissing() {
        UUID id = UUID.randomUUID();
        doThrow(new com.Orka.authorization.AuthorizationException(com.Orka.authorization.AuthorizationException.Reason.NOT_FOUND, "no"))
                .when(authorizationService).require("eve", Action.VIEW, ResourceRef.workflowDefinition(id));

        var error = assertThrows(StatusRuntimeException.class, () -> definitionManagerService.getWorkflowDefinition(
                com.Orka.apiContract.generated.GetWorkflowDefinitionRequest.newBuilder().setId(id.toString()).setUsername("eve").build()));

        assertEquals(Status.Code.NOT_FOUND, error.getStatus().getCode());
        verify(workflowDefinitionRepository, never()).findById(any());
    }
}
