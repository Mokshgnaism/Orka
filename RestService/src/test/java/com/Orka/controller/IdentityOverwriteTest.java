package com.Orka.controller;

import com.Orka.apiContract.generated.*;
import com.Orka.controller.RestBlueprintController.RestDefinitionController;
import com.Orka.controller.RestRunController.RestRunController;
import com.Orka.grpc.client.DefinitionManagerClient;
import com.Orka.grpc.client.RunManagerClient;
import com.Orka.user.User;
import io.grpc.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class IdentityOverwriteTest {

    private final DefinitionManagerClient definitionClient = mock(DefinitionManagerClient.class);
    private final RunManagerClient runClient = mock(RunManagerClient.class);
    private final RestDefinitionController definitionController = new RestDefinitionController(definitionClient);
    private final RestRunController runController = new RestRunController(runClient);

    @BeforeEach
    void loginAsAlice() {
        User alice = User.builder().username("alice").email("alice@example.com").build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(alice, null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createDefinitionUsesPrincipalForUsernameAndCreator() {
        when(definitionClient.createWorkflowDefinition(any())).thenReturn(CreateWorkflowDefinitionResponse.getDefaultInstance());

        definitionController.createWorkflowDefinition(CreateWorkflowDefinitionRequest.newBuilder()
                .setUsername("mallory").setCreatorName("mallory").build());

        ArgumentCaptor<CreateWorkflowDefinitionRequest> sent = ArgumentCaptor.forClass(CreateWorkflowDefinitionRequest.class);
        verify(definitionClient).createWorkflowDefinition(sent.capture());
        assertThat(sent.getValue().getUsername()).isEqualTo("alice");
        assertThat(sent.getValue().getCreatorName()).isEqualTo("alice");
    }

    @Test
    void createDefinitionMapsInvalidArgumentTo400() {
        when(definitionClient.createWorkflowDefinition(any()))
                .thenThrow(Status.INVALID_ARGUMENT.withDescription("Invalid role").asRuntimeException());

        ResponseEntity<?> response = definitionController.createWorkflowDefinition(CreateWorkflowDefinitionRequest.getDefaultInstance());

        assertThat(response.getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void startWorkflowUsesPrincipal() {
        when(runClient.startWorkflowRun(any())).thenReturn(StartWorkflowRunResponse.newBuilder().setId("r").build());

        runController.startWorkflow(StartWorkflowRunRequest.newBuilder().setUsername("mallory").build());

        ArgumentCaptor<StartWorkflowRunRequest> sent = ArgumentCaptor.forClass(StartWorkflowRunRequest.class);
        verify(runClient).startWorkflowRun(sent.capture());
        assertThat(sent.getValue().getUsername()).isEqualTo("alice");
    }

    @Test
    void startWorkflowPassesThroughManagerStatusCode() {
        when(runClient.startWorkflowRun(any())).thenReturn(StartWorkflowRunResponse.newBuilder()
                .setHttpResponse(ProtoHttpResponse.newBuilder().setStatusCode(403)).build());

        assertThat(runController.startWorkflow(StartWorkflowRunRequest.getDefaultInstance()).getStatusCode().value())
                .isEqualTo(403);
    }

    @Test
    void provideInputUsesPrincipalInsteadOfRejecting() {
        when(runClient.provideInput(any())).thenReturn(ProvideInputResponse.newBuilder()
                .setDone(true).setHttpResponse(ProtoHttpResponse.newBuilder().setStatusCode(200)).build());

        ResponseEntity<ProtoHttpResponse> response = runController.provideInput(
                ProvideInputRequest.newBuilder().setUsername("mallory").setTaskRunId("x").build());

        ArgumentCaptor<ProvideInputRequest> sent = ArgumentCaptor.forClass(ProvideInputRequest.class);
        verify(runClient).provideInput(sent.capture());
        assertThat(sent.getValue().getUsername()).isEqualTo("alice");
        assertThat(response.getStatusCode().value()).isEqualTo(200);
    }
}
