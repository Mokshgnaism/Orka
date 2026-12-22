package com.Orka.service;
import com.Orka.Assembler.WorkflowRunGraphAssembler.WorkflowRunGraphAssembler;
import com.Orka.apiContract.generated.*;
import com.Orka.authorization.Action;
import com.Orka.authorization.AuthorizationDtoMapper;
import com.Orka.authorization.AuthorizationException;
import com.Orka.authorization.AuthorizationService;
import com.Orka.authorization.ResourceRef;
import com.Orka.authorization.ResourceType;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.Assembler.WorkflowRunAssembler.WorkflowRunAssembler;
import com.Orka.repository.WorkflowDefinitionRepository;
import com.Orka.entities.definition.WorkflowSettings;
import com.Orka.entities.runtime.RunEvent;
import com.Orka.repository.RunEventRepository;
import com.Orka.repository.WorkflowSettingsRepository;
import com.Orka.util.JsonUtility;
import com.Orka.repository.WorkflowRunRepository;
import com.Orka.service.publisher.WorkflowEventPublisher;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import com.Orka.util.AfterCommit;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Slf4j
@Service
@Transactional
public class  WorkflowRunService {
    private final WorkflowDefinitionRepository workflowDefinitionRepository;
    private final WorkflowRunRepository workflowRunRepository;
    private final TaskRunService taskRunService;
    private final WorkflowEventPublisher workflowEventPublisher;
    private final AuthorizationService authorizationService;
    private final WorkflowSettingsRepository settings;
    private final RunEventRepository events;

    public WorkflowRunService(WorkflowDefinitionRepository workflowDefinitionRepository, WorkflowRunRepository workflowRunRepository, TaskRunService taskRunService, WorkflowEventPublisher workflowEventPublisher, AuthorizationService authorizationService,
                              WorkflowSettingsRepository settings, RunEventRepository events) {
        this.settings = settings;
        this.events = events;
        this.workflowDefinitionRepository = workflowDefinitionRepository;
        this.workflowRunRepository = workflowRunRepository;
        this.taskRunService = taskRunService;
        this.workflowEventPublisher = workflowEventPublisher;
        this.authorizationService = authorizationService;
    }

    public StartWorkflowRunResponse startWorkflowRun(StartWorkflowRunRequest request){
        return startWorkflowRun(request, false);
    }

    public StartWorkflowRunResponse startWorkflowRun(StartWorkflowRunRequest request, boolean scheduled){
        UUID workflowDefinitionId = TaskRunService.parseId(request.getId());
        if(workflowDefinitionId == null){
            return startResponse(404, "workflow definition not found", null);
        }
        try {
            authorizationService.require(request.getUsername(), Action.START_RUN, ResourceRef.workflowDefinition(workflowDefinitionId));
        } catch (AuthorizationException e) {
            return startResponse(e.statusCode(), e.getMessage(), null);
        }
        WorkflowDefinition workflowDefinition = workflowDefinitionRepository.findById(workflowDefinitionId).orElse(null);
        if(workflowDefinition == null){
            return startResponse(404, "workflow definition not found", null);
        }
        if(request.getNewest()){
            WorkflowDefinition newest = workflowDefinitionRepository.findVersions(workflowDefinition.getCreatorName(), workflowDefinition.getName()).getFirst();
            if(!newest.getId().equals(workflowDefinitionId)){
                // Asked again from the start: who may start it is said by each version.
                return startWorkflowRun(request.toBuilder().setId(newest.getId().toString()).setNewest(false).build(), scheduled);
            }
        }
        if(settings.findByCreatorNameAndName(workflowDefinition.getCreatorName(), workflowDefinition.getName()).filter(WorkflowSettings::isPaused).isPresent()){
            return startResponse(409, "this workflow is paused", null);
        }
        WorkflowRun workflowRun;
        try {
            workflowRun = WorkflowRunAssembler.assemble(workflowDefinition,
                    request.getWorkflowAuthorizationList(), request.getTaskRunAuthorizationList(), request.getUsername());
            RunVariables.set(workflowRun, request.getVariablesMap());
        } catch (IllegalArgumentException e) {
            return startResponse(400, e.getMessage(), null);
        }
        workflowRun.setScheduled(scheduled);
        WorkflowRun saved = workflowRunRepository.save(workflowRun);
        events.save(RunEvent.of(RunEvent.Kind.STARTED, saved, scheduled ? null : request.getUsername(), scheduled ? "By its schedule" : null));
        // Consumers load the run by id as soon as they see the event, so it must be committed first.
        AfterCommit.run(() -> workflowEventPublisher.publish_workflow_created_event(saved.getId()));
        return startResponse(200, "", saved.getId());
    }

    private static StartWorkflowRunResponse startResponse(int statusCode, String error, UUID runId){
        StartWorkflowRunResponse.Builder builder = StartWorkflowRunResponse.newBuilder()
                .setError(error)
                .setHttpResponse(ProtoHttpResponse.newBuilder().setStatusCode(statusCode).setError(error));
        if (runId != null) {
            builder.setId(runId.toString());
        }
        return builder.build();
    }

    /** Runs in one list. Older ones are still there, and found on the page of their workflow. */
    static final int LISTED = 300;

    public GetAllWorkflowRunsResponse getAllWorkflowRuns(GetAllWorkflowRunsRequest request){
        String username = request.getUsername();
        WorkflowDefinition of = null;
        if(!request.getWorkflowDefinitionId().isEmpty()){
            UUID id = TaskRunService.parseId(request.getWorkflowDefinitionId());
            of = id == null ? null : workflowDefinitionRepository.findById(id).orElse(null);
            if(of == null)
                return GetAllWorkflowRunsResponse.getDefaultInstance();
        }
        List<UUID> listed = workflowRunRepository.findListed(username, of == null ? null : of.getCreatorName(), of == null ? null : of.getName(), LISTED);
        List<WorkflowRun> visibleRuns = authorizationService.filterVisible(
                username, ResourceType.WORKFLOW_RUN, workflowRunRepository.findAllById(listed), WorkflowRun::getId);
        List<WorkflowRunDTO>workflowRunDTOS = visibleRuns.stream().map(run -> toWorkflowRunDTO(run, username)).toList();
        return GetAllWorkflowRunsResponse.newBuilder().addAllWorkflowRuns(workflowRunDTOS).build();
    }

    WorkflowRunDTO toWorkflowRunDTO(WorkflowRun workflowRun, String username){
        var builder = WorkflowRunDTO.newBuilder().setId(workflowRun.getId().toString())
                .setNumberOfTasks(workflowRun.getTaskRuns() == null ? 0 : workflowRun.getTaskRuns().size());
        if (workflowRun.getWorkflowDefinition() != null) {
            builder.setWorkflowDefinitionId(workflowRun.getWorkflowDefinition().getId().toString())
                    .setWorkflowDefinitionName(Objects.toString(workflowRun.getWorkflowDefinition().getName(), ""))
                    .setWorkflowDefinitionVersion(Objects.requireNonNullElse(workflowRun.getWorkflowDefinition().getVersion(), 0));
        }
        builder.setStartedBy(Objects.toString(workflowRun.getStartedBy(), ""))
                .setStatusReason(Objects.toString(workflowRun.getStatusReason(), ""));
        if (workflowRun.getStatus() != null) {
            builder.setStatus(workflowRun.getStatus().toString());
        }
        if (workflowRun.getStartedAt() != null) {
            builder.setStartedAt(workflowRun.getStartedAt().toString());
        }
        if (workflowRun.getCompletedAt() != null) {
            builder.setCompletedAt(workflowRun.getCompletedAt().toString());
        }
        builder.setScheduled(Boolean.TRUE.equals(workflowRun.getScheduled()));
        if (authorizationService.can(username, Action.MANAGE_ACCESS, ResourceRef.workflowRun(workflowRun.getId()))) {
            builder.setControllable(true);
            builder.addAllAuthorizations(AuthorizationDtoMapper.workflowRunGrants(workflowRun));
        }
        return builder.build();
    }

    public GetSingleWorkflowRunResponse getWorkflowRunById(GetSingleWorkflowRunRequest request, String username){
        UUID workflowRunId = TaskRunService.parseId(request.getId());
        if(workflowRunId == null){
            return getResponseForSingleWorkflowRun(404,"workflow run not found");
        }
        try {
            authorizationService.require(username, Action.VIEW, ResourceRef.workflowRun(workflowRunId));
        } catch (AuthorizationException e) {
            return getResponseForSingleWorkflowRun(e.statusCode(), e.getMessage());
        }
        WorkflowRun workflowRun = workflowRunRepository.findById(workflowRunId).orElse(null);
        if(workflowRun == null){
            return getResponseForSingleWorkflowRun(404,"workflow run not found");
        }
        WorkflowRunDTO.Builder workflowRunDTO = toWorkflowRunDTO(workflowRun, username).toBuilder();
        if(workflowRun.getVariables() != null){
            workflowRun.getVariables().forEach(variable -> workflowRunDTO.putVariables(variable.getName(), JsonUtility.translateToProtobufValue(variable.getValue())));
        }
        List<GetSingleTaskRunResponse> taskRuns= workflowRun.getTaskRuns().stream().map(taskRun -> taskRunService.getTaskRunById(taskRun.getId().toString(),username)).toList();
        WorkflowRunGraph workflowRunGraph = WorkflowRunGraphAssembler.assemble(workflowRun);
        return GetSingleWorkflowRunResponse.newBuilder().addAllTaskRuns(taskRuns)
                .setWorkflowRun(workflowRunDTO)
                .addAllEvents(events.findTop500ByWorkflowRunIdOrderByAtDesc(workflowRunId).stream().map(WorkflowRunService::toEventDTO).toList())
                .setWorkflowRunGraph(workflowRunGraph)
                .setHttpResponse(
                        ProtoHttpResponse.newBuilder()
                                .setStatusCode(200)
                                .setError("")
                                .build()
                )
                .build();
    }

    private static RunEventDTO toEventDTO(RunEvent event){
        return RunEventDTO.newBuilder().setKind(event.getKind()).setAt(event.getAt().toString())
                .setTaskRunId(Objects.toString(event.getTaskRunId(), "")).setTaskName(Objects.toString(event.getTaskName(), ""))
                .setStateName(Objects.toString(event.getStateName(), "")).setActor(Objects.toString(event.getActor(), ""))
                .setMessage(Objects.toString(event.getMessage(), "")).build();
    }

    private static GetSingleWorkflowRunResponse getResponseForSingleWorkflowRun(int statusCode, String message){
        return GetSingleWorkflowRunResponse.newBuilder().setHttpResponse(
                ProtoHttpResponse.newBuilder()
                        .setStatusCode(statusCode)
                        .setError(message)
                        .build()
        ).build();
    }
}
