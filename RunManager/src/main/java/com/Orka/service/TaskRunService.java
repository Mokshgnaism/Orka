package com.Orka.service;

import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE;
import com.Orka.util.AfterCommit;
import com.Orka.entities.definition.StateDefinition;

import com.Orka.apiContract.generated.*;
import com.Orka.authorization.Action;
import com.Orka.authorization.AuthorizationDtoMapper;
import com.Orka.authorization.AuthorizationException;
import com.Orka.authorization.AuthorizationService;
import com.Orka.authorization.ResourceRef;
import com.Orka.authorization.ResourceType;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.RunEvent;
import com.Orka.repository.RunEventRepository;
import com.Orka.repository.WorkflowDefinitionRepository;
import com.Orka.repository.WorkflowRunRepository;
import com.Orka.repository.StateRunRepository;
import com.Orka.repository.TaskRunRepository;
import com.Orka.service.publisher.TaskRunEventPublisher;
import com.Orka.util.JsonUtility;
import com.Orka.util.ProtoEnumMapper;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@Transactional
@Slf4j
public class TaskRunService {

    private final TaskRunRepository taskRunRepository;
    private final StateRunRepository stateRunRepository;
    private final TaskRunEventPublisher taskRunEventPublisher;
    private final AuthorizationService authorizationService;
    private final WorkflowRunRepository workflowRunRepository;
    private final RunEventRepository events;
    private final WorkflowDefinitionRepository workflowDefinitionRepository;

    public TaskRunService(TaskRunRepository taskRunRepository, StateRunRepository stateRunRepository, TaskRunEventPublisher taskRunEventPublisher, AuthorizationService authorizationService,
                          WorkflowRunRepository workflowRunRepository, RunEventRepository events, WorkflowDefinitionRepository workflowDefinitionRepository) {
        this.workflowDefinitionRepository = workflowDefinitionRepository;
        this.workflowRunRepository = workflowRunRepository;
        this.events = events;
        this.taskRunRepository = taskRunRepository;
        this.stateRunRepository = stateRunRepository;
        this.taskRunEventPublisher = taskRunEventPublisher;
        this.authorizationService = authorizationService;
    }


    public ProvideInputResponse _provideInput(ProvideInputRequest request){
        UUID taskRunID = parseId(request.getTaskRunId());
        if(taskRunID==null){
            return getNotAvailableResponse("taskRun not found for the given id",404);
        }
        // Before anything else is read: Automata may be moving the task, or someone else be answering it.
        taskRunRepository.findWorkflowRunId(taskRunID).ifPresent(workflowRunRepository::findByIdForUpdate);
        try {
            authorizationService.require(request.getUsername(), Action.PROVIDE_INPUT, ResourceRef.taskRun(taskRunID));
        } catch (AuthorizationException e) {
            return getNotAvailableResponse(e.getMessage(), e.statusCode());
        }
        TaskRun taskRun = taskRunRepository.findById(taskRunID).orElse(null);
        if(taskRun==null){
            return getNotAvailableResponse("taskRun not found for the given id",404);
        }
        WorkflowRunStatus runStatus = taskRun.getWorkflowRun() == null ? null : taskRun.getWorkflowRun().getStatus();
        if(runStatus == WorkflowRunStatus.COMPLETED || runStatus == WorkflowRunStatus.FAILED || runStatus == WorkflowRunStatus.CANCELLED)
            return getNotAvailableResponse("this workflow has already ended",409);
        StateRun stateRun = taskRun.getCurrentStateRun();
        if(stateRun==null)
            return getNotAvailableResponse("no active state found for the given task run",404);
        StateDefinition stateDefinition = stateRun.getStateDefinition();
        if(stateDefinition == null || stateDefinition.getInputDefinition()==null)
            return getNotAvailableResponse("the state does not accept any input please check",404);
        if(stateDefinition.getInternalState() != ORKA_INTERNAL_STATE.WAITING_FOR_INPUT)
            return getNotAvailableResponse("the current state is not waiting for input",409);
        if(stateRun.getAnsweredAt() != null)
            return getNotAvailableResponse("someone has already answered this",409);

        // Work on a copy: setValue edits in place, and a rejected input must leave the stored one untouched.
        JsonNode currentInput = stateRun.getInput() == null ? null : stateRun.getInput().deepCopy();
        JsonNode updatedInput;
        try {
            JsonNode givenInput = JsonUtility.translateFromProtobufValue(request.getInputVal());
            updatedInput = JsonUtility.setValue(currentInput,request.getPath(),givenInput);
        } catch (IllegalArgumentException e) {
            return getNotAvailableResponse("invalid input path '" + request.getPath() + "': " + e.getMessage(),400);
        }
        String schemaViolations = InputSchemaValidator.violations(stateDefinition.getInputDefinition().getJsonSchema(), updatedInput);
        if (schemaViolations != null) {
            return getNotAvailableResponse("input does not match the state's schema: " + schemaViolations,400);
        }

        stateRun.setInput(updatedInput);
        stateRun.setInputProvidedAt(Instant.now());
        // Fields may be sent one by one. Once all are there Automata may conclude that nothing leads on and stop the run.
        if (request.getPath().equals("$") || InputSchemaValidator.hasEveryField(stateDefinition.getInputDefinition().getJsonSchema(), updatedInput)) {
            stateRun.setAnsweredAt(Instant.now());
        }
        stateRunRepository.save(stateRun);
        if (taskRun.getWorkflowRun() != null) {
            events.save(RunEvent.of(RunEvent.Kind.ANSWERED, stateRun, request.getUsername(), null));
        }

        return ProvideInputResponse.newBuilder().setDone(true)
                .setHttpResponse(
                        ProtoHttpResponse.newBuilder()
                                .setError("")
                                .setStatusCode(200).build()
                ).build();
    }


    public ProvideInputResponse provideInput(ProvideInputRequest request) {
        ProvideInputResponse response = _provideInput(request);
        if (!response.getDone()) {
            return response;
        }
        byte[] event = TaskRunInputProvidedEvent.newBuilder()
                .setTaskRunID(request.getTaskRunId())
                .build()
                .toByteArray();
        // Automata reads the input from the database when it gets the event: commit first.
        AfterCommit.run(() -> taskRunEventPublisher.publish_input_provided_event(UUID.fromString(request.getTaskRunId()), event));
        return response;
    }

    static UUID parseId(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException | NullPointerException e) {
            return null;
        }
    }

    private ProvideInputResponse getNotAvailableResponse(String message,int statusCode){
        return ProvideInputResponse.newBuilder().
                setDone(false).
                setHttpResponse(
                        ProtoHttpResponse.newBuilder()
                                .setError(message)
                                .setStatusCode(statusCode)
                                .build()
                ).build();
    }


//    BULK REQUEST
    public GetAllTaskRunsResponse getAllTaskRuns(GetAllTaskRunsRequest request){
        String username = request.getUsername();
        com.Orka.entities.definition.WorkflowDefinition of = null;
        if (!request.getWorkflowDefinitionId().isEmpty()) {
            UUID id = parseId(request.getWorkflowDefinitionId());
            of = id == null ? null : workflowDefinitionRepository.findById(id).orElse(null);
            if (of == null) {
                return GetAllTaskRunsResponse.getDefaultInstance();
            }
        }
        List<UUID> listed = taskRunRepository.findListed(username, of == null ? null : of.getCreatorName(), of == null ? null : of.getName(), WorkflowRunService.LISTED);
        List<TaskRun> visibleTaskRuns = authorizationService.filterVisible(
                username, ResourceType.TASK_RUN, taskRunRepository.findAllById(listed), TaskRun::getId);
        authorizationService.prepare(username, ResourceType.WORKFLOW_RUN, visibleTaskRuns.stream().map(taskRun -> taskRun.getWorkflowRun().getId()).toList());
        List<TaskRunDTO>taskRunDTOS = visibleTaskRuns.stream()
                .map(taskRun -> toTaskRunDTO(taskRun, username))
                .toList();
        return GetAllTaskRunsResponse.newBuilder().addAllTaskRuns(taskRunDTOS).build();
    }

    TaskRunDTO toTaskRunDTO(TaskRun taskRun, String username) {

        TaskRunDTO.Builder builder = TaskRunDTO.newBuilder();

        if (taskRun.getId() != null) {
            builder.setId(taskRun.getId().toString());
        }

        WorkflowRun workflowRun = taskRun.getWorkflowRun();
        if (workflowRun != null && workflowRun.getId() != null
                && authorizationService.can(username, Action.MANAGE_ACCESS, ResourceRef.workflowRun(workflowRun.getId()))) {
            builder.addAllAuthorizations(AuthorizationDtoMapper.taskRunGrants(taskRun));
            builder.addAllAssignees(RunControlService.assignees(taskRun)).setAssignable(!RunControlService.isOver(workflowRun));
        }

        if(workflowRun != null && workflowRun.getWorkflowDefinition()!=null){
            builder.setWorkflowDefinitionName(Objects.toString(workflowRun.getWorkflowDefinition().getName(), ""));
            builder.setOwner(Objects.toString(workflowRun.getWorkflowDefinition().getCreatorName(), ""));
        }



        if (taskRun.getWorkflowRun() != null && taskRun.getWorkflowRun().getId() != null) {
            builder.setWorkflowRunId(taskRun.getWorkflowRun().getId().toString());
        }

        if (taskRun.getTaskDefinition() != null && taskRun.getTaskDefinition().getId() != null) {
            builder.setTaskDefinitionId(taskRun.getTaskDefinition().getId().toString());
        }

        if (taskRun.getTaskDefinitionName() != null) {
            builder.setTaskDefinitionName(taskRun.getTaskDefinitionName());
        }

        if (taskRun.getCurrentStateRun() != null
                && taskRun.getCurrentStateRun().getStateDefinition() != null
                && taskRun.getCurrentStateRun().getStateDefinition().getId() != null) {
            builder.setCurrentStateDefinitionId(
                    taskRun.getCurrentStateRun()
                            .getStateDefinition()
                            .getId()
                            .toString());
            builder.setCurrentInternalState(ProtoEnumMapper.toProto(taskRun.getCurrentStateRun().getStateDefinition().getInternalState(),OrkaInternalState.class));
        }

        if (workflowRun != null && workflowRun.getStatus() != null) {
            builder.setWorkflowRunStatus(workflowRun.getStatus().toString());
        }
        StateRun current = taskRun.getCurrentStateRun();
        boolean open = workflowRun != null && (workflowRun.getStatus() == WorkflowRunStatus.RUNNING || workflowRun.getStatus() == WorkflowRunStatus.CREATED);
        if (open && current != null && current.getAnsweredAt() == null && current.getStateDefinition() != null
                && current.getStateDefinition().getInternalState() == ORKA_INTERNAL_STATE.WAITING_FOR_INPUT) {
            builder.setDueAt(Objects.toString(current.dueAt(), ""));
            builder.setWaitingSince(Objects.toString(current.getEnteredAt(), ""));
            builder.setWaitingForYou(authorizationService.can(username, Action.PROVIDE_INPUT, ResourceRef.taskRun(taskRun.getId())));
        }
        builder.setRetryable(RunControlService.isRetryable(taskRun));
        builder.setAnswered(taskRun.getCurrentStateRun() != null && taskRun.getCurrentStateRun().getAnsweredAt() != null);

        if (taskRun.getCurrentStateDefinitionName() != null) {
            builder.setCurrentStateDefinitionName(
                    taskRun.getCurrentStateDefinitionName());
        }

        if (taskRun.getCurrentStateRun() != null
                && taskRun.getCurrentStateRun().getId() != null) {
            builder.setCurrentStateRunId(
                    taskRun.getCurrentStateRun().getId().toString());
        }

        if (taskRun.getRetryCount() != null) {
            builder.setRetryCount(taskRun.getRetryCount());
        }

        if (taskRun.getStatus() != null) {
            builder.setStatus(taskRun.getStatus().toString());
        }

        if (taskRun.getStartedAt() != null) {
            builder.setStartedAt(taskRun.getStartedAt().toString());
        }

        if (taskRun.getCompletedAt() != null) {
            builder.setCompletedAt(taskRun.getCompletedAt().toString());
        }

        return builder.build();
    }

    public GetSingleTaskRunResponse getTaskRunById(String id,String username){
        UUID taskRunId = parseId(id);
        if(taskRunId==null){
            return getResponse(404,"task run by id not found",false);
        }
        try {
            authorizationService.require(username, Action.VIEW, ResourceRef.taskRun(taskRunId));
        } catch (AuthorizationException e) {
            return getResponse(e.statusCode(), e.getMessage(), false);
        }
        TaskRun taskRun = taskRunRepository.findById(taskRunId).orElse(null);
        if(taskRun==null){
            return getResponse(404,"task run by id not found",false);
        }
        TaskRunDTO taskRunDTO = toTaskRunDTO(taskRun, username);

        GetSingleTaskRunResponse.Builder builder =
                GetSingleTaskRunResponse.newBuilder();

        if (taskRunDTO != null) {
            builder.setTaskRun(taskRunDTO);
        }

        if (taskRun.getCurrentStateRun() != null) {
            builder.setCurrentStateRun(
                    toStateRunDTO(taskRun.getCurrentStateRun()));

        }

        builder.setHttpResponse(
                ProtoHttpResponse.newBuilder()
                        .setStatusCode(200)
                        .setError("")
                        .build()
        );

        return builder.build();
    }


    /** Someone who is asked again starts from what was answered before. */
    private static JsonNode shownInput(StateRun stateRun){
        if (stateRun.getAnsweredAt() != null || !(stateRun.getPreviousInput() instanceof com.fasterxml.jackson.databind.node.ObjectNode previous)) {
            return stateRun.getInput();
        }
        var shown = previous.deepCopy();
        if (stateRun.getInput() instanceof com.fasterxml.jackson.databind.node.ObjectNode current) {
            shown.setAll(current);
        }
        return shown;
    }

    private StateRunDTO toStateRunDTO(StateRun stateRun){
        var builder = StateRunDTO.newBuilder().setStateRunId(stateRun.getId().toString());
        if (stateRun.getStateDefinition().getInputDefinition() != null) {
            builder.setInputSchema(Objects.toString(stateRun.getStateDefinition().getInputDefinition().getJsonSchema(), ""));
        }
        if (stateRun.getStateDefinition().getOutputDefinition() != null) {
            builder.setOutputSchema(Objects.toString(stateRun.getStateDefinition().getOutputDefinition().getJsonSchema(), ""));
        }
        builder.setInputValue(JsonUtility.translateToProtobufValue(shownInput(stateRun)))
                .setOutputValue(JsonUtility.translateToProtobufValue(stateRun.getOutput()))
                .setInternalState(ProtoEnumMapper.toProto(stateRun.getStateDefinition().getInternalState(),OrkaInternalState.class));
        if(stateRun.getStateDefinition().getScriptDefinition()!=null){
            builder.setScriptDefinition(toScriptDefinitionDTO(stateRun.getStateDefinition().getScriptDefinition()));
        }

        return builder.build();
    }

    private GetSingleTaskRunResponse getResponse(int statusCode,String message,boolean isSuccess){
        return GetSingleTaskRunResponse.newBuilder().setHttpResponse(
                ProtoHttpResponse.newBuilder().setError(message)
                        .setStatusCode(statusCode)
                        .build()
        ).build();
    }

    private ScriptDefinition toScriptDefinitionDTO(com.Orka.entities.definition.ScriptDefinition scriptDefinition){
        return ScriptDefinition.newBuilder().
                setDockerImage(scriptDefinition.getDockerImage())
                .setScriptName(scriptDefinition.getScriptName())
                .setEntryCommand(scriptDefinition.getEntryCommand())
                .setTimeout(Objects.requireNonNullElse(scriptDefinition.getTimeout(), 0))
                .setMaxRetries(Objects.requireNonNullElse(scriptDefinition.getMaxRetries(), 0))
                .build();
    }
}
