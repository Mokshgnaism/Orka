package com.Orka.authorization;

import com.Orka.ENUM.AuthEnums.TASK_DEFINITION_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.TASK_RUN_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.WORKFLOW_DEFINITION_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.WORKFLOW_RUN_AUTH_ROLE;
import com.Orka.apiContract.generated.TaskDefinitionAuthRole;
import com.Orka.apiContract.generated.TaskRunAuthRole;
import com.Orka.apiContract.generated.WorkflowDefinitionAuthRole;
import com.Orka.apiContract.generated.WorkflowRunAuthRole;

public final class AuthRoleMapper {

    private AuthRoleMapper() {
    }

    public static WORKFLOW_DEFINITION_AUTH_ROLE toEntity(WorkflowDefinitionAuthRole role) {
        return switch (role) {
            case WORKFLOW_DEFINITION_MANAGER -> WORKFLOW_DEFINITION_AUTH_ROLE.MANAGER;
            case WORKFLOW_DEFINITION_CONFIGURATOR -> WORKFLOW_DEFINITION_AUTH_ROLE.CONFIGURATOR;
            case WORKFLOW_DEFINITION_VIEWER -> WORKFLOW_DEFINITION_AUTH_ROLE.VIEWER;
            case null, default -> throw invalid(role);
        };
    }

    public static TASK_DEFINITION_AUTH_ROLE toEntity(TaskDefinitionAuthRole role) {
        return switch (role) {
            case TASK_DEFINITION_MANAGER -> TASK_DEFINITION_AUTH_ROLE.MANAGER;
            case TASK_DEFINITION_CONFIGURATOR -> TASK_DEFINITION_AUTH_ROLE.CONFIGURATOR;
            case TASK_DEFINITION_VIEWER -> TASK_DEFINITION_AUTH_ROLE.VIEWER;
            case TASK_DEFINITION_CANDIDATE_ASSIGNEE -> TASK_DEFINITION_AUTH_ROLE.CANDIDATE_ASSIGNEE;
            case null, default -> throw invalid(role);
        };
    }

    public static WORKFLOW_RUN_AUTH_ROLE toEntity(WorkflowRunAuthRole role) {
        return switch (role) {
            case WORKFLOW_RUN_MANAGER -> WORKFLOW_RUN_AUTH_ROLE.MANAGER;
            case WORKFLOW_RUN_CONFIGURATOR -> WORKFLOW_RUN_AUTH_ROLE.CONFIGURATOR;
            case null, default -> throw invalid(role);
        };
    }

    public static TASK_RUN_AUTH_ROLE toEntity(TaskRunAuthRole role) {
        return switch (role) {
            case TASK_RUN_ASSIGNEE -> TASK_RUN_AUTH_ROLE.ASSIGNEE;
            case TASK_RUN_VIEWER -> TASK_RUN_AUTH_ROLE.VIEWER;
            case null, default -> throw invalid(role);
        };
    }

    public static WorkflowDefinitionAuthRole toProto(WORKFLOW_DEFINITION_AUTH_ROLE role) {
        return switch (role) {
            case MANAGER -> WorkflowDefinitionAuthRole.WORKFLOW_DEFINITION_MANAGER;
            case CONFIGURATOR -> WorkflowDefinitionAuthRole.WORKFLOW_DEFINITION_CONFIGURATOR;
            case VIEWER -> WorkflowDefinitionAuthRole.WORKFLOW_DEFINITION_VIEWER;
            case null -> WorkflowDefinitionAuthRole.WORKFLOW_UNSPECIFIED;
        };
    }

    public static TaskDefinitionAuthRole toProto(TASK_DEFINITION_AUTH_ROLE role) {
        return switch (role) {
            case MANAGER -> TaskDefinitionAuthRole.TASK_DEFINITION_MANAGER;
            case CONFIGURATOR -> TaskDefinitionAuthRole.TASK_DEFINITION_CONFIGURATOR;
            case VIEWER -> TaskDefinitionAuthRole.TASK_DEFINITION_VIEWER;
            case CANDIDATE_ASSIGNEE -> TaskDefinitionAuthRole.TASK_DEFINITION_CANDIDATE_ASSIGNEE;
            case null -> TaskDefinitionAuthRole.TASK_UNSPECIFIED;
        };
    }

    public static WorkflowRunAuthRole toProto(WORKFLOW_RUN_AUTH_ROLE role) {
        return switch (role) {
            case MANAGER -> WorkflowRunAuthRole.WORKFLOW_RUN_MANAGER;
            case CONFIGURATOR -> WorkflowRunAuthRole.WORKFLOW_RUN_CONFIGURATOR;
            case null -> WorkflowRunAuthRole.WORKFLOW_RUN_UNSPECIFIED;
        };
    }

    public static TaskRunAuthRole toProto(TASK_RUN_AUTH_ROLE role) {
        return switch (role) {
            case ASSIGNEE -> TaskRunAuthRole.TASK_RUN_ASSIGNEE;
            case VIEWER -> TaskRunAuthRole.TASK_RUN_VIEWER;
            case null -> TaskRunAuthRole.TASK_RUN_UNSPECIFIED;
        };
    }

    private static IllegalArgumentException invalid(Object role) {
        return new IllegalArgumentException("Invalid role: " + role);
    }
}
