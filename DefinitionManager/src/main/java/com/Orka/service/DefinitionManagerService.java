package com.Orka.service;

import com.Orka.authorization.AuthorizationException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.util.JsonFormat;
import java.time.Instant;
import java.util.UUID;
import com.Orka.apiContract.generated.*;
import com.Orka.assembler.WorkflowDefinitionAssembler;
import com.Orka.assembler.WorkflowDefinitionExporter;
import com.Orka.authorization.Action;
import com.Orka.authorization.AuthorizationDtoMapper;
import com.Orka.authorization.AuthorizationService;
import com.Orka.authorization.ResourceRef;
import com.Orka.authorization.ResourceType;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.publisher.KafkaPublisher;
import com.Orka.apiContract.generated.UpdateWorkflowSettingsRequest;
import com.Orka.entities.definition.WorkflowSettings;
import com.Orka.repository.WorkflowSettingsRepository;
import com.Orka.util.CronSchedule;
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

    private static final ObjectMapper JSON = new ObjectMapper();
    private final WorkflowDefinitionRepository workflowDefinitionRepository;
    private final KafkaPublisher kafkaPublisher;
    private final AuthorizationService authorizationService;
    private final WorkflowSettingsRepository settings;

    public DefinitionManagerService(WorkflowDefinitionRepository workflowDefinitionRepository,
                                    KafkaPublisher kafkaPublisher,
                                    AuthorizationService authorizationService,
                                    WorkflowSettingsRepository settings) {
        this.settings = settings;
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
            createdWorkflowDefinition.setCreatedAt(Instant.now());
            createdWorkflowDefinition.setSource(source(request));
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

    /** What to open in the builder again. Who submitted it is stored elsewhere and does not belong in a copy. */
    private static String source(CreateWorkflowDefinitionRequest request) {
        try {
            return JsonFormat.printer().omittingInsignificantWhitespace()
                    .print(request.toBuilder().clearUsername().clearCreatorName());
        } catch (InvalidProtocolBufferException e) {
            throw new IllegalArgumentException("The definition cannot be written as JSON: " + e.getMessage(), e);
        }
    }

    public GetWorkflowDefinitionResponse getWorkflowDefinition(GetWorkflowDefinitionRequest request) {
        UUID id;
        try {
            id = UUID.fromString(request.getId());
            authorizationService.require(request.getUsername(), Action.VIEW, ResourceRef.workflowDefinition(id));
        } catch (IllegalArgumentException | AuthorizationException e) {
            throw Status.NOT_FOUND.withDescription("workflow definition not found").asRuntimeException();
        }
        WorkflowDefinition definition = workflowDefinitionRepository.findById(id).orElseThrow(() ->
                Status.NOT_FOUND.withDescription("workflow definition not found").asRuntimeException());
        WorkflowDefinitionDTO shown = convertToDTO(definition, request.getUsername());
        String source = definition.getSource() != null ? definition.getSource() : source(WorkflowDefinitionExporter.export(definition));
        return GetWorkflowDefinitionResponse.newBuilder()
                .setDefinition(shown)
                .setSource(shown.getManageable() ? source : withoutGrants(source))
                .build();
    }

    /** Pauses a workflow or gives it a schedule. Scheduled runs are started in the name of whoever set the schedule. */
    public WorkflowDefinitionDTO updateSettings(UpdateWorkflowSettingsRequest request) {
        WorkflowDefinition definition;
        try {
            UUID id = UUID.fromString(request.getId());
            authorizationService.require(request.getUsername(), Action.MANAGE_ACCESS, ResourceRef.workflowDefinition(id));
            definition = workflowDefinitionRepository.findById(id).orElseThrow();
        } catch (AuthorizationException e) {
            throw (e.statusCode() == 403 ? Status.PERMISSION_DENIED : Status.NOT_FOUND).withDescription(e.getMessage()).asRuntimeException();
        } catch (IllegalArgumentException | java.util.NoSuchElementException e) {
            throw Status.NOT_FOUND.withDescription("workflow definition not found").asRuntimeException();
        }
        WorkflowSettings entry = settings.findByCreatorNameAndName(definition.getCreatorName(), definition.getName())
                .orElseGet(() -> new WorkflowSettings(definition.getCreatorName(), definition.getName()));
        if (request.hasCron()) {
            entry.setCron(request.getCron().isBlank() ? null : request.getCron().trim());
            entry.setZone(request.getZone().isBlank() ? "UTC" : request.getZone());
            entry.setScheduledBy(request.getUsername());
            entry.setProblem(null);
        }
        if (request.hasPaused()) {
            entry.setPaused(request.getPaused());
        }
        if (request.hasArchived()) {
            entry.setArchived(request.getArchived());
            entry.setPaused(request.getArchived());
        }
        try {
            // Counted from now, also after a pause: what was missed on purpose is not made up for.
            entry.setNextRunAt(entry.getCron() == null ? null : CronSchedule.next(entry.getCron(), entry.getZone(), Instant.now()));
        } catch (IllegalArgumentException e) {
            throw Status.INVALID_ARGUMENT.withDescription(e.getMessage()).asRuntimeException();
        }
        settings.save(entry);
        return convertToDTO(definition, request.getUsername());
    }

    /** Who has access is only the managers' business, and the source says it in several places. */
    private static String withoutGrants(String source) {
        try {
            ObjectNode definition = (ObjectNode) JSON.readTree(source);
            definition.remove("authorizations");
            definition.path("taskDefinitions").forEach(task -> ((ObjectNode) task).remove("authorizations"));
            if (definition.hasNonNull("drawing")) {
                ObjectNode drawing = (ObjectNode) JSON.readTree(definition.get("drawing").asText());
                drawing.putArray("grants");
                drawing.path("tasks").forEach(task -> ((ObjectNode) task).putArray("grants"));
                definition.put("drawing", JSON.writeValueAsString(drawing));
            }
            return JSON.writeValueAsString(definition);
        } catch (JsonProcessingException | ClassCastException e) {
            return ""; // rather nothing than too much
        }
    }

    WorkflowDefinitionDTO convertToDTO(WorkflowDefinition workflowDefinition, String username) {
        WorkflowDefinitionDTO.Builder builder = WorkflowDefinitionDTO.newBuilder()
                .setId(workflowDefinition.getId().toString())
                .setName(Objects.toString(workflowDefinition.getName(), ""))
                .setCreatedBy(Objects.toString(workflowDefinition.getCreatorName(), ""))
                .setVersion(Objects.requireNonNullElse(workflowDefinition.getVersion(), 0))
                .setCreatedAt(Objects.toString(workflowDefinition.getCreatedAt(), ""))
                .setOpenable(workflowDefinition.getSource() != null || workflowDefinition.getStartState() != null)
                .setNumberOfTasks(workflowDefinition.getTasks() == null ? 0 : workflowDefinition.getTasks().size());
        if (workflowDefinition.getTasks() != null) {
            workflowDefinition.getTasks().forEach(task -> builder.addTaskNames(Objects.toString(task.getName(), "")));
        }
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
        builder.setDescription(Objects.toString(workflowDefinition.getDescription(), ""));
        settings.findByCreatorNameAndName(workflowDefinition.getCreatorName(), workflowDefinition.getName()).ifPresent(entry -> builder
                .setPaused(entry.isPaused()).setArchived(entry.isArchived())
                .setCron(Objects.toString(entry.getCron(), "")).setZone(Objects.toString(entry.getZone(), ""))
                .setNextRunAt(entry.isPaused() ? "" : Objects.toString(entry.getNextRunAt(), ""))
                .setScheduleProblem(Objects.toString(entry.getProblem(), "")));
        var allowed = authorizationService.actions(username, ResourceRef.workflowDefinition(workflowDefinition.getId()));
        builder.setStartable(allowed.contains(Action.START_RUN)).setManageable(allowed.contains(Action.MANAGE_ACCESS));
        if (allowed.contains(Action.MANAGE_ACCESS)) {
            builder.addAllAuthorizations(AuthorizationDtoMapper.workflowDefinitionGrants(workflowDefinition));
        }
        return builder.build();
    }
}
