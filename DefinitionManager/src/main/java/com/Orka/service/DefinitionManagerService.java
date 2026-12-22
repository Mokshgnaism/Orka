package com.Orka.service;

import com.Orka.apiContract.generated.*;
import com.Orka.assembler.WorkflowDefinitionAssembler;
import com.Orka.authorization.Action;
import com.Orka.authorization.AuthorizationDtoMapper;
import com.Orka.authorization.AuthorizationService;
import com.Orka.authorization.ResourceRef;
import com.Orka.authorization.ResourceType;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.publisher.KafkaPublisher;
import com.Orka.repository.WorkflowDefinitionRepository;
import com.Orka.util.AfterCommit;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

@Slf4j
@Service
@Transactional
public class DefinitionManagerService {

    private final WorkflowDefinitionRepository workflowDefinitionRepository;
    private final KafkaPublisher kafkaPublisher;
    private final AuthorizationService authorizationService;

    public DefinitionManagerService(WorkflowDefinitionRepository workflowDefinitionRepository,
                                    KafkaPublisher kafkaPublisher,
                                    AuthorizationService authorizationService) {
        this.workflowDefinitionRepository = workflowDefinitionRepository;
        this.kafkaPublisher = kafkaPublisher;
        this.authorizationService = authorizationService;
    }

    public void createWorkflowDefinition(
            CreateWorkflowDefinitionRequest request,
            StreamObserver<CreateWorkflowDefinitionResponse> responseObserver) {
        final WorkflowDefinition createdWorkflowDefinition;
        try {
            createdWorkflowDefinition = WorkflowDefinitionAssembler.assembleWorkflowDefinition(request);
        } catch (IllegalArgumentException e) {
            responseObserver.onError(Status.INVALID_ARGUMENT.withDescription(e.getMessage()).asRuntimeException());
            return;
        }
        try {
            workflowDefinitionRepository.save(createdWorkflowDefinition);

            CreateWorkflowDefinitionResponse response =
                    CreateWorkflowDefinitionResponse.newBuilder()
                            .setWorkflowDefinitionId(createdWorkflowDefinition.getId().toString())
                            .build();
            // Answer only once the definition is committed: the client may start a run right away.
            AfterCommit.run(() -> {
                kafkaPublisher.publish_workflowDefinitionStarted(createdWorkflowDefinition.getId());
                responseObserver.onNext(response);
                responseObserver.onCompleted();
            });
        } catch (Exception e) {
            log.error("Failed to create workflow definition", e);
            responseObserver.onError(
                    Status.INTERNAL
                            .withDescription(e.getMessage())
                            .withCause(e)
                            .asRuntimeException()
            );
        }
    }

    public void getAllWorkflowDefinitions(StreamObserver<GetAllWorkflowDefinitionsResponse> streamObserver, String username) {
        List<WorkflowDefinition> visible = authorizationService.filterVisible(
                username,
                ResourceType.WORKFLOW_DEFINITION,
                workflowDefinitionRepository.findVisibleCandidates(username),
                WorkflowDefinition::getId);
        List<WorkflowDefinitionDTO> workflowDefinitionDTOS = visible.stream()
                .map(definition -> convertToDTO(definition, username))
                .toList();
        GetAllWorkflowDefinitionsResponse response = GetAllWorkflowDefinitionsResponse.newBuilder()
                .addAllWorkflowDefinitions(workflowDefinitionDTOS)
                .build();
        streamObserver.onNext(response);
        streamObserver.onCompleted();
    }

    WorkflowDefinitionDTO convertToDTO(WorkflowDefinition workflowDefinition, String username) {
        WorkflowDefinitionDTO.Builder builder = WorkflowDefinitionDTO.newBuilder()
                .setId(workflowDefinition.getId().toString())
                .setName(Objects.toString(workflowDefinition.getName(), ""))
                .setCreatedBy(Objects.toString(workflowDefinition.getCreatorName(), ""))
                .setNumberOfTasks(workflowDefinition.getTasks() == null ? 0 : workflowDefinition.getTasks().size());
        if (workflowDefinition.getStartTaskDefinitionId() != null) {
            builder.setStartTaskId(workflowDefinition.getStartTaskDefinitionId().toString());
        }
        var startState = workflowDefinition.getStartState();
        if (startState != null) {
            if (startState.getId() != null) {
                builder.setStartStateId(startState.getId().toString());
            }
            builder.setStartStateName(Objects.toString(startState.getName(), ""));
            if (startState.getTaskDefinition() != null) {
                builder.setStartTaskName(Objects.toString(startState.getTaskDefinition().getName(), ""));
            }
        }
        if (authorizationService.can(username, Action.MANAGE_ACCESS, ResourceRef.workflowDefinition(workflowDefinition.getId()))) {
            builder.addAllAuthorizations(AuthorizationDtoMapper.workflowDefinitionGrants(workflowDefinition));
        }
        return builder.build();
    }
}
