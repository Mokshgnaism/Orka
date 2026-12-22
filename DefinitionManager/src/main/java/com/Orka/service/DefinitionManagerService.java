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
import com.Orka.ENUM.AuthEnums.WORKFLOW_DEFINITION_AUTH_ROLE;
import com.Orka.apiContract.generated.UpdateWorkflowAccessRequest;
import com.Orka.authorization.AuthRoleMapper;
import com.Orka.entities.authorization.WorkflowDefinitionAuthorization;
import com.Orka.repository.UserRepository;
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
    private final UserRepository users;

    public DefinitionManagerService(WorkflowDefinitionRepository workflowDefinitionRepository,
                                    KafkaPublisher kafkaPublisher,
                                    AuthorizationService authorizationService,
                                    WorkflowSettingsRepository settings,
                                    UserRepository users) {
        this.settings = settings;
        this.users = users;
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
            // Whoever publishes need not know how many versions there are.
            workflowDefinitionRepository.findVersions(createdWorkflowDefinition.getCreatorName(), createdWorkflowDefinition.getName()).stream()
                    .map(WorkflowDefinition::getVersion).filter(Objects::nonNull).max(Integer::compare)
                    .filter(newest -> createdWorkflowDefinition.getVersion() == null || createdWorkflowDefinition.getVersion() <= newest)
                    .ifPresent(newest -> createdWorkflowDefinition.setVersion(newest + 1));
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
                .setSource(shown.getManageable() ? withGrants(source, shown) : withoutGrants(source))
                .build();
    }

    /** @throws io.grpc.StatusRuntimeException when there is no such definition, or the user may not manage it */
    private WorkflowDefinition managed(String definitionId, String username) {
        try {
            UUID id = UUID.fromString(definitionId);
            authorizationService.require(username, Action.MANAGE_ACCESS, ResourceRef.workflowDefinition(id));
            return workflowDefinitionRepository.findById(id).orElseThrow();
        } catch (AuthorizationException e) {
            throw (e.statusCode() == 403 ? Status.PERMISSION_DENIED : Status.NOT_FOUND).withDescription(e.getMessage()).asRuntimeException();
        } catch (IllegalArgumentException | java.util.NoSuchElementException e) {
            throw Status.NOT_FOUND.withDescription("workflow definition not found").asRuntimeException();
        }
    }

    /** Shares a workflow. All its versions get the same people: a run of an older one is still a run of this workflow. */
    public WorkflowDefinitionDTO updateAccess(UpdateWorkflowAccessRequest request) {
        WorkflowDefinition definition = managed(request.getId(), request.getUsername());
        java.util.Map<String, WORKFLOW_DEFINITION_AUTH_ROLE> wanted = new java.util.LinkedHashMap<>();
        for (var grant : request.getAuthorizationsList()) {
            if (users.findByUsername(grant.getUsername()).isEmpty()) {
                throw Status.INVALID_ARGUMENT.withDescription("nobody is called \"" + grant.getUsername() + "\"").asRuntimeException();
            }
            try {
                wanted.put(grant.getUsername(), AuthRoleMapper.toEntity(grant.getAuthorization()));
            } catch (IllegalArgumentException e) {
                throw Status.INVALID_ARGUMENT.withDescription(e.getMessage()).asRuntimeException();
            }
        }
        wanted.remove(definition.getCreatorName());
        for (WorkflowDefinition version : workflowDefinitionRepository.findVersions(definition.getCreatorName(), definition.getName())) {
            version.getAuthorizationList().clear();
            wanted.forEach((username, role) -> version.getAuthorizationList().add(WorkflowDefinitionAuthorization.builder()
                    .workflowDefinition(version).workflowDefinitionId(version.getId()).username(username).authRole(role).build()));
        }
        settings.findByCreatorNameAndName(definition.getCreatorName(), definition.getName()).ifPresent(entry -> {
            String by = entry.getScheduledBy();
            WORKFLOW_DEFINITION_AUTH_ROLE role = wanted.get(by);
            if (by != null && !by.equals(definition.getCreatorName()) && (role == null || role == WORKFLOW_DEFINITION_AUTH_ROLE.VIEWER)) {
                // Scheduled runs start in this name, which may start none any more.
                entry.setScheduledBy(wanted.get(request.getUsername()) == null ? definition.getCreatorName() : request.getUsername());
            }
        });
        return convertToDTO(definition, request.getUsername());
    }

    /** Pauses a workflow or gives it a schedule. Scheduled runs are started in the name of whoever set the schedule. */
    public WorkflowDefinitionDTO updateSettings(UpdateWorkflowSettingsRequest request) {
        WorkflowDefinition definition = managed(request.getId(), request.getUsername());
        settings.createIfMissing(definition.getCreatorName(), definition.getName());
        WorkflowSettings entry = settings.findForUpdate(definition.getCreatorName(), definition.getName()).orElseThrow();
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

    /** The workflow may have been shared with others since. Publishing it again must not undo that. */
    private static String withGrants(String source, WorkflowDefinitionDTO shown) {
        try {
            ObjectNode definition = (ObjectNode) JSON.readTree(source);
            var grants = definition.putArray("authorizations");
            var drawn = JSON.createArrayNode();
            shown.getAuthorizationsList().forEach(grant -> {
                grants.addObject().put("username", grant.getUsername()).put("authorization", grant.getAuthorization().name());
                drawn.addObject().put("username", grant.getUsername()).put("role", grant.getAuthorization().name());
            });
            if (definition.hasNonNull("drawing")) {
                ObjectNode drawing = (ObjectNode) JSON.readTree(definition.get("drawing").asText());
                drawing.set("grants", drawn);
                definition.put("drawing", JSON.writeValueAsString(drawing));
            }
            return JSON.writeValueAsString(definition);
        } catch (JsonProcessingException | ClassCastException e) {
            return source;
        }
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
