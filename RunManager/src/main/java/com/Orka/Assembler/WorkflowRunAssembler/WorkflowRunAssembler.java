package com.Orka.Assembler.WorkflowRunAssembler;

import com.Orka.ENUM.AuthEnums.WORKFLOW_RUN_AUTH_ROLE;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.apiContract.generated.TotalAuthForOneTaskRun;
import com.Orka.apiContract.generated.WorkflowRunAuthorization;
import com.Orka.authorization.AuthRoleMapper;
import com.Orka.entities.authorization.TaskRunAuthorization;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class WorkflowRunAssembler {

    /**
     * Builds a run from its definition. The starter always becomes WorkflowRun MANAGER.
     * Grants are deduplicated by (username, role).
     *
     * @throws IllegalArgumentException for an unknown task name, a blank username or an unspecified role
     */
    public static WorkflowRun assemble(WorkflowDefinition workflowDefinition,
                                       List<WorkflowRunAuthorization> workflowRunAuthorizationDTOS,
                                       List<TotalAuthForOneTaskRun> taskRunAuthorizationDTOS,
                                       String starterUsername) {
        WorkflowRun workflowRun = new WorkflowRun();
        workflowRun.setWorkflowDefinition(workflowDefinition);
        workflowRun.setStatus(WorkflowRunStatus.CREATED);
        workflowRun.setStartedAt(Instant.now());
        workflowRun.setStartedBy(starterUsername);
        workflowRun.setCompletedAt(null);

        List<TaskRun> taskRuns = workflowDefinition.getTasks().stream()
                .map(taskDefinition -> TaskRunAssembler.assemble(taskDefinition, workflowRun))
                .toList();

        Map<String, com.Orka.entities.authorization.WorkflowRunAuthorization> runGrants = new LinkedHashMap<>();
        runGrants.put(starterUsername + "|" + WORKFLOW_RUN_AUTH_ROLE.MANAGER,
                WorkflowRunAuthorizationAssembler.assemble(starterUsername, WORKFLOW_RUN_AUTH_ROLE.MANAGER, workflowRun));
        for (WorkflowRunAuthorization dto : workflowRunAuthorizationDTOS) {
            var grant = WorkflowRunAuthorizationAssembler.assemble(dto, workflowRun);
            runGrants.putIfAbsent(grant.getUsername() + "|" + grant.getAuthRole(), grant);
        }
        workflowRun.setAuthorizations(new ArrayList<>(runGrants.values()));

        Map<String, TaskRun> nameToTaskRun = new HashMap<>();
        for (TaskRun taskRun : taskRuns) {
            nameToTaskRun.put(taskRun.getTaskDefinition().getName(), taskRun);
            taskRun.setAuthorizations(new ArrayList<>());
        }
        for (TotalAuthForOneTaskRun taskRunAuth : taskRunAuthorizationDTOS) {
            TaskRun taskRun = nameToTaskRun.get(taskRunAuth.getName());
            if (taskRun == null) {
                throw new IllegalArgumentException("Unknown task name in grants: " + taskRunAuth.getName());
            }
            for (var dto : taskRunAuth.getTaskRunAuthorizationsList()) {
                if (dto.getUsername().isBlank()) {
                    throw new IllegalArgumentException("Grant username must not be blank");
                }
                var role = AuthRoleMapper.toEntity(dto.getAuthRole());
                boolean duplicate = taskRun.getAuthorizations().stream()
                        .anyMatch(a -> a.getUsername().equals(dto.getUsername()) && a.getAuthRole() == role);
                if (!duplicate) {
                    TaskRunAuthorization grant = new TaskRunAuthorization();
                    grant.setTaskRun(taskRun);
                    grant.setUsername(dto.getUsername());
                    grant.setAuthRole(role);
                    taskRun.getAuthorizations().add(grant);
                }
            }
        }

        workflowRun.setTaskRuns(taskRuns);

        List<com.Orka.internal.Variable> variables = workflowDefinition.getVariableDefinitions().stream()
                .map(varDef -> VariableAssembler.assemble(varDef, workflowRun))
                .toList();
        workflowRun.setVariables(variables);

        return workflowRun;
    }
}
