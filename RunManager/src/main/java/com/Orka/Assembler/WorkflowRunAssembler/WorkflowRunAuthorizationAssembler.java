package com.Orka.Assembler.WorkflowRunAssembler;

import com.Orka.ENUM.AuthEnums.WORKFLOW_RUN_AUTH_ROLE;
import com.Orka.authorization.AuthRoleMapper;
import com.Orka.entities.authorization.WorkflowRunAuthorization;
import com.Orka.entities.runtime.WorkflowRun;

public class WorkflowRunAuthorizationAssembler {

    public static WorkflowRunAuthorization assemble(com.Orka.apiContract.generated.WorkflowRunAuthorization dto, WorkflowRun workflowRun) {
        return assemble(dto.getUsername(), AuthRoleMapper.toEntity(dto.getAuthRole()), workflowRun);
    }

    public static WorkflowRunAuthorization assemble(String username, WORKFLOW_RUN_AUTH_ROLE role, WorkflowRun workflowRun) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Grant username must not be blank");
        }
        WorkflowRunAuthorization authorization = new WorkflowRunAuthorization();
        authorization.setUsername(username);
        authorization.setAuthRole(role);
        authorization.setWorkflowRun(workflowRun);
        return authorization;
    }
}
