package com.Orka.service;

import com.Orka.ENUM.AuthEnums.TASK_RUN_AUTH_ROLE;
import com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE;
import com.Orka.apiContract.generated.*;
import com.Orka.authorization.Action;
import com.Orka.authorization.AuthorizationException;
import com.Orka.authorization.AuthorizationService;
import com.Orka.authorization.ResourceRef;
import com.Orka.authorization.ResourceType;
import com.Orka.entities.definition.InputDefinition;
import com.Orka.entities.definition.StateDefinition;
import com.Orka.entities.definition.TaskDefinition;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.repository.StateRunRepository;
import com.Orka.repository.TaskRunRepository;
import com.Orka.service.publisher.TaskRunEventPublisher;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.google.protobuf.Struct;
import com.google.protobuf.Value;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TaskRunServiceTest {

    private final TaskRunRepository taskRunRepository = mock(TaskRunRepository.class);
    private final StateRunRepository stateRunRepository = mock(StateRunRepository.class);
    private final TaskRunEventPublisher publisher = mock(TaskRunEventPublisher.class);
    private final AuthorizationService authorization = mock(AuthorizationService.class);
    private final TaskRunService service = new TaskRunService(taskRunRepository, stateRunRepository, publisher, authorization,
            mock(com.Orka.repository.WorkflowRunRepository.class), mock(com.Orka.repository.RunEventRepository.class), mock(com.Orka.repository.WorkflowDefinitionRepository.class));

    private TaskRun taskRun;
    private WorkflowRun run;

    @BeforeEach
    void setUp() {
        WorkflowDefinition definition = new WorkflowDefinition();
        definition.setId(UUID.randomUUID());
        definition.setName("approval");
        definition.setCreatorName("owner");

        run = new WorkflowRun();
        run.setId(UUID.randomUUID());
        run.setWorkflowDefinition(definition);

        TaskDefinition taskDefinition = new TaskDefinition();
        taskDefinition.setId(UUID.randomUUID());

        StateDefinition stateDefinition = new StateDefinition();
        stateDefinition.setId(UUID.randomUUID());
        stateDefinition.setInternalState(ORKA_INTERNAL_STATE.WAITING_FOR_INPUT);
        stateDefinition.setInputDefinition(new InputDefinition());

        StateRun stateRun = new StateRun();
        stateRun.setId(UUID.randomUUID());
        stateRun.setStateDefinition(stateDefinition);
        stateRun.setInput(JsonNodeFactory.instance.objectNode());

        taskRun = new TaskRun();
        taskRun.setId(UUID.randomUUID());
        taskRun.setWorkflowRun(run);
        taskRun.setTaskDefinition(taskDefinition);
        taskRun.setCurrentStateRun(stateRun);
        stateRun.setTaskRun(taskRun);
        taskRun.setAuthorizations(new ArrayList<>(List.of(
                new com.Orka.entities.authorization.TaskRunAuthorization(UUID.randomUUID(), taskRun, "dave", TASK_RUN_AUTH_ROLE.VIEWER),
                new com.Orka.entities.authorization.TaskRunAuthorization(UUID.randomUUID(), taskRun, "legacy", null))));

        when(taskRunRepository.findById(taskRun.getId())).thenReturn(Optional.of(taskRun));
    }

    private ProvideInputRequest input(String taskRunId) {
        return ProvideInputRequest.newBuilder().setUsername("dave").setTaskRunId(taskRunId)
                .setPath("$.approval").setInputVal(Value.newBuilder().setStringValue("approved")).build();
    }

    @Test
    void insideATransactionTheInputEventIsPublishedOnlyAfterCommit() {
        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
        try {
            service.provideInput(input(taskRun.getId().toString()));
            verify(publisher, never()).publish_input_provided_event(any(), any());
            org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations().forEach(org.springframework.transaction.support.TransactionSynchronization::afterCommit);
            verify(publisher, times(1)).publish_input_provided_event(eq(taskRun.getId()), any());
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void deniedProvideInputReturns403AndChangesNothing() {
        doThrow(new AuthorizationException(AuthorizationException.Reason.FORBIDDEN, "no"))
                .when(authorization).require("dave", Action.PROVIDE_INPUT, ResourceRef.taskRun(taskRun.getId()));

        ProvideInputResponse response = service.provideInput(input(taskRun.getId().toString()));

        assertThat(response.getDone()).isFalse();
        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(403);
        verify(publisher, never()).publish_input_provided_event(any(), any());
        verify(stateRunRepository, never()).save(any());
    }

    @Test
    void allowedProvideInputSavesAndPublishesOnce() {
        ProvideInputResponse response = service.provideInput(input(taskRun.getId().toString()));

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(200);
        verify(stateRunRepository).save(taskRun.getCurrentStateRun());
        verify(publisher, times(1)).publish_input_provided_event(eq(taskRun.getId()), any());
    }

    @Test
    void inputToAStateThatIsNotWaitingForInputIs409AndChangesNothing() {
        taskRun.getCurrentStateRun().getStateDefinition().setInternalState(ORKA_INTERNAL_STATE.COMPLETED);

        ProvideInputResponse response = service.provideInput(input(taskRun.getId().toString()));

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(409);
        verify(stateRunRepository, never()).save(any());
        verify(publisher, never()).publish_input_provided_event(any(), any());
    }

    @Test
    void malformedPathIs400AndChangesNothing() {
        ProvideInputRequest request = input(taskRun.getId().toString()).toBuilder().setPath("approval").build();

        ProvideInputResponse response = service.provideInput(request);

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(400);
        verify(stateRunRepository, never()).save(any());
        verify(publisher, never()).publish_input_provided_event(any(), any());
    }

    @Test
    void inputViolatingTheStateSchemaIs400AndChangesNothing() {
        taskRun.getCurrentStateRun().getStateDefinition().getInputDefinition()
                .setJsonSchema("{\"type\":\"object\",\"properties\":{\"approval\":{\"type\":\"boolean\"}}}");

        ProvideInputResponse response = service.provideInput(input(taskRun.getId().toString()));

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(400);
        assertThat(response.getHttpResponse().getError()).contains("approval");
        assertThat(taskRun.getCurrentStateRun().getInput().has("approval")).isFalse();
        verify(stateRunRepository, never()).save(any());
        verify(publisher, never()).publish_input_provided_event(any(), any());
    }

    @Test
    void inputMatchingTheStateSchemaIsAccepted() {
        taskRun.getCurrentStateRun().getStateDefinition().getInputDefinition()
                .setJsonSchema("{\"type\":\"object\",\"properties\":{\"approval\":{\"type\":\"boolean\"}}}");
        ProvideInputRequest request = input(taskRun.getId().toString()).toBuilder()
                .setInputVal(Value.newBuilder().setBoolValue(true)).build();

        ProvideInputResponse response = service.provideInput(request);

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(200);
        verify(stateRunRepository).save(taskRun.getCurrentStateRun());
    }

    /** One field at a time can never satisfy a schema with two required fields. */
    @Test
    void theWholeFormCanBeGivenAtOnceAndKeepsWhatWasThere() throws Exception {
        taskRun.getCurrentStateRun().setInput(JsonNodeFactory.instance.objectNode().put("order", "A1"));
        taskRun.getCurrentStateRun().getStateDefinition().getInputDefinition().setJsonSchema(
                "{\"type\":\"object\",\"properties\":{\"approved\":{\"type\":\"boolean\"},\"score\":{\"type\":\"integer\"}},\"required\":[\"approved\",\"score\"]}");
        Struct form = Struct.newBuilder()
                .putFields("approved", Value.newBuilder().setBoolValue(true).build())
                .putFields("score", Value.newBuilder().setNumberValue(4).build()).build();
        ProvideInputRequest request = input(taskRun.getId().toString()).toBuilder().setPath("$")
                .setInputVal(Value.newBuilder().setStructValue(form)).build();

        ProvideInputResponse response = service.provideInput(request);

        assertThat(response.getHttpResponse().getError()).isEmpty();
        assertThat(taskRun.getCurrentStateRun().getInput())
                .isEqualTo(new com.fasterxml.jackson.databind.ObjectMapper().readTree("{\"order\":\"A1\",\"approved\":true,\"score\":4.0}")); // protobuf numbers are doubles
        verify(publisher, times(1)).publish_input_provided_event(eq(taskRun.getId()), any());
    }

    @Test
    void theWholeFormMustBeAnObject() {
        ProvideInputResponse response = service.provideInput(input(taskRun.getId().toString()).toBuilder().setPath("$").build());

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(400);
        verify(stateRunRepository, never()).save(any());
    }

    @Test
    void malformedTaskRunIdReturns404WithoutPublishing() {
        ProvideInputResponse response = service.provideInput(input("not-a-uuid"));

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(404);
        verify(publisher, never()).publish_input_provided_event(any(), any());
    }

    @Test
    void getTaskRunByIdWithoutViewReturns404() {
        doThrow(new AuthorizationException(AuthorizationException.Reason.NOT_FOUND, "no"))
                .when(authorization).require("mallory", Action.VIEW, ResourceRef.taskRun(taskRun.getId()));

        GetSingleTaskRunResponse response = service.getTaskRunById(taskRun.getId().toString(), "mallory");

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(404);
        assertThat(response.hasTaskRun()).isFalse();
    }

    @Test
    void getTaskRunByIdWithMalformedIdReturns404() {
        assertThat(service.getTaskRunById("nope", "dave").getHttpResponse().getStatusCode()).isEqualTo(404);
    }

    @Test
    void getTaskRunByIdWorksForStateWithoutOutputDefinition() {
        GetSingleTaskRunResponse response = service.getTaskRunById(taskRun.getId().toString(), "dave");

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(200);
        assertThat(response.getTaskRun().getId()).isEqualTo(taskRun.getId().toString());
    }

    @Test
    void getAllTaskRunsReturnsOnlyWhatFilterVisibleKeeps() {
        TaskRun hidden = new TaskRun();
        hidden.setId(UUID.randomUUID());
        List<UUID> ids = List.of(taskRun.getId(), hidden.getId());
        when(taskRunRepository.findListed("dave", null, null, WorkflowRunService.LISTED)).thenReturn(ids);
        when(taskRunRepository.findAllById(ids)).thenReturn(List.of(taskRun, hidden));
        when(authorization.filterVisible(eq("dave"), eq(ResourceType.TASK_RUN), eq(List.of(taskRun, hidden)), any()))
                .thenReturn(List.of(taskRun));

        GetAllTaskRunsResponse response = service.getAllTaskRuns(GetAllTaskRunsRequest.newBuilder().setUsername("dave").build());

        assertThat(response.getTaskRunsList()).extracting(TaskRunDTO::getId).containsExactly(taskRun.getId().toString());
    }

    @Test
    void grantListsHiddenWithoutManageAccessOnParentRun() {
        GetSingleTaskRunResponse response = service.getTaskRunById(taskRun.getId().toString(), "dave");

        assertThat(response.getTaskRun().getAuthorizationsList()).isEmpty();
    }

    @Test
    void grantListsShownToRunManagerWithMappedRoles() {
        when(authorization.can("bob", Action.MANAGE_ACCESS, ResourceRef.workflowRun(run.getId()))).thenReturn(true);

        GetSingleTaskRunResponse response = service.getTaskRunById(taskRun.getId().toString(), "bob");

        assertThat(response.getTaskRun().getAuthorizationsList())
                .extracting(TaskRunAuthorization::getUsername, TaskRunAuthorization::getAuthRole)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("dave", TaskRunAuthRole.TASK_RUN_VIEWER),
                        org.assertj.core.groups.Tuple.tuple("legacy", TaskRunAuthRole.TASK_RUN_UNSPECIFIED));
    }

    private void askFor(String... fields) {
        var schema = JsonNodeFactory.instance.objectNode();
        var properties = schema.putObject("properties");
        for (String field : fields) properties.putObject(field).put("type", "string");
        taskRun.getCurrentStateRun().getStateDefinition().getInputDefinition().setJsonSchema(schema.toString());
    }

    @Test
    void theAnswerIsCompleteOnlyOnceEveryFieldIsThere() {
        askFor("approval", "note");

        service.provideInput(input(taskRun.getId().toString()));
        assertThat(taskRun.getCurrentStateRun().getAnsweredAt()).isNull();

        service.provideInput(input(taskRun.getId().toString()).toBuilder().setPath("$.note").build());
        assertThat(taskRun.getCurrentStateRun().getAnsweredAt()).isNotNull();
    }

    @Test
    void aWholeFormIsACompleteAnswerEvenWithoutItsOptionalFields() {
        askFor("approval", "note");

        service.provideInput(input(taskRun.getId().toString()).toBuilder().setPath("$").setInputVal(Value.newBuilder()
                .setStructValue(Struct.newBuilder().putFields("approval", Value.newBuilder().setStringValue("yes").build()))).build());

        assertThat(taskRun.getCurrentStateRun().getAnsweredAt()).isNotNull();
    }

    @Test
    void aRunThatHasEndedTakesNoMoreInput() {
        run.setStatus(com.Orka.ENUM.status.WorkflowRunStatus.FAILED);

        ProvideInputResponse response = service.provideInput(input(taskRun.getId().toString()));

        assertThat(response.getHttpResponse().getStatusCode()).isEqualTo(409);
        verify(stateRunRepository, never()).save(any());
    }

    @Test
    void aTaskSaysWhetherItWaitsForWhoeverIsAsking() {
        run.setStatus(com.Orka.ENUM.status.WorkflowRunStatus.RUNNING);
        when(authorization.can("dave", Action.PROVIDE_INPUT, ResourceRef.taskRun(taskRun.getId()))).thenReturn(true);

        assertThat(service.toTaskRunDTO(taskRun, "dave").getWaitingForYou()).isTrue();
        assertThat(service.toTaskRunDTO(taskRun, "eve").getWaitingForYou()).isFalse();
        run.setStatus(com.Orka.ENUM.status.WorkflowRunStatus.FAILED);
        assertThat(service.toTaskRunDTO(taskRun, "dave").getWaitingForYou()).isFalse();
    }

    @Test
    void whoeverAnswersSecondIsToldSoAndChangesNothing() {
        service.provideInput(input(taskRun.getId().toString()).toBuilder().setPath("$").setInputVal(Value.newBuilder().setStructValue(Struct.newBuilder()
                .putFields("approval", Value.newBuilder().setStringValue("first").build()))).build());

        ProvideInputResponse second = service.provideInput(input(taskRun.getId().toString()));

        assertThat(second.getHttpResponse().getStatusCode()).isEqualTo(409);
        assertThat(taskRun.getCurrentStateRun().getInput().get("approval").asText()).isEqualTo("first");
        verify(publisher, times(1)).publish_input_provided_event(any(), any());
    }

    @Test
    void someoneAskedAgainStartsFromTheirLastAnswer() {
        StateRun state = taskRun.getCurrentStateRun();
        state.setInput(JsonNodeFactory.instance.objectNode().put("fresh", 2));
        state.setPreviousInput(JsonNodeFactory.instance.objectNode().put("text", "old").put("fresh", 1));
        Struct shown = service.getTaskRunById(taskRun.getId().toString(), "dave").getCurrentStateRun().getInputValue().getStructValue();
        assertThat(shown.getFieldsOrThrow("text").getStringValue()).isEqualTo("old");
        assertThat(shown.getFieldsOrThrow("fresh").getNumberValue()).isEqualTo(2);
    }
}
