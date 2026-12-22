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

    public WorkflowRunService(WorkflowDefinitionRepository workflowDefinitionRepository, WorkflowRunRepository workflowRunRepository, TaskRunService taskRunService, WorkflowEventPublisher workflowEventPublisher, AuthorizationService authorizationService) {
        this.workflowDefinitionRepository = workflowDefinitionRepository;
        this.workflowRunRepository = workflowRunRepository;
        this.taskRunService = taskRunService;
        this.workflowEventPublisher = workflowEventPublisher;
        this.authorizationService = authorizationService;
    }

    public StartWorkflowRunResponse startWorkflowRun(StartWorkflowRunRequest request){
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
        WorkflowRun workflowRun;
        try {
            workflowRun = WorkflowRunAssembler.assemble(workflowDefinition,
                    request.getWorkflowAuthorizationList(), request.getTaskRunAuthorizationList(), request.getUsername());
        } catch (IllegalArgumentException e) {
            return startResponse(400, e.getMessage(), null);
        }
        WorkflowRun saved = workflowRunRepository.save(workflowRun);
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

    public GetAllWorkflowRunsResponse getAllWorkflowRuns(String username){
        List<WorkflowRun> visibleRuns = authorizationService.filterVisible(
                username, ResourceType.WORKFLOW_RUN, workflowRunRepository.findAuthorizedWorkflowRuns(username), WorkflowRun::getId);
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
        if (authorizationService.can(username, Action.MANAGE_ACCESS, ResourceRef.workflowRun(workflowRun.getId()))) {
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
        WorkflowRunDTO workflowRunDTO = toWorkflowRunDTO(workflowRun, username);
        List<GetSingleTaskRunResponse> taskRuns= workflowRun.getTaskRuns().stream().map(taskRun -> taskRunService.getTaskRunById(taskRun.getId().toString(),username)).toList();
        WorkflowRunGraph workflowRunGraph = WorkflowRunGraphAssembler.assemble(workflowRun);
        return GetSingleWorkflowRunResponse.newBuilder().addAllTaskRuns(taskRuns)
                .setWorkflowRun(workflowRunDTO)
                .setWorkflowRunGraph(workflowRunGraph)
                .setHttpResponse(
                        ProtoHttpResponse.newBuilder()
                                .setStatusCode(200)
                                .setError("")
                                .build()
                )
                .build();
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
