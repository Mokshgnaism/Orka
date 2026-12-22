package com.Orka.authorization;

import com.Orka.apiContract.generated.TaskRunAuthorization;
import com.Orka.apiContract.generated.WorkflowDefinitionAuthorization;
import com.Orka.apiContract.generated.WorkflowRunAuthorization;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** Maps grant rows to their proto DTOs. Callers decide whether the caller may see them (MANAGE_ACCESS). */
public final class AuthorizationDtoMapper {

    private AuthorizationDtoMapper() {
    }

    public static List<TaskRunAuthorization> taskRunGrants(TaskRun taskRun) {
        return nonNull(taskRun.getAuthorizations()).stream()
                .map(a -> TaskRunAuthorization.newBuilder()
                        .setUsername(Objects.toString(a.getUsername(), ""))
                        .setAuthRole(AuthRoleMapper.toProto(a.getAuthRole()))
                        .build())
                .toList();
    }

    public static List<WorkflowRunAuthorization> workflowRunGrants(WorkflowRun run) {
        return nonNull(run.getAuthorizations()).stream()
                .map(a -> WorkflowRunAuthorization.newBuilder()
                        .setUsername(Objects.toString(a.getUsername(), ""))
                        .setAuthRole(AuthRoleMapper.toProto(a.getAuthRole()))
                        .build())
                .toList();
    }

    public static List<WorkflowDefinitionAuthorization> workflowDefinitionGrants(WorkflowDefinition definition) {
        return nonNull(definition.getAuthorizationList()).stream()
                .map(a -> WorkflowDefinitionAuthorization.newBuilder()
                        .setUsername(Objects.toString(a.getUsername(), ""))
                        .setAuthorization(AuthRoleMapper.toProto(a.getAuthRole()))
                        .build())
                .toList();
    }

    private static <T> Collection<T> nonNull(Collection<T> items) {
        return items == null ? List.of() : items;
    }
}
