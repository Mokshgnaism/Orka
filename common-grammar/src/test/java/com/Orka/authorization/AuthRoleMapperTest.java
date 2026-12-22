package com.Orka.authorization;

import com.Orka.ENUM.AuthEnums.TASK_DEFINITION_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.TASK_RUN_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.WORKFLOW_DEFINITION_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.WORKFLOW_RUN_AUTH_ROLE;
import com.Orka.apiContract.generated.TaskDefinitionAuthRole;
import com.Orka.apiContract.generated.TaskRunAuthRole;
import com.Orka.apiContract.generated.WorkflowDefinitionAuthRole;
import com.Orka.apiContract.generated.WorkflowRunAuthRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthRoleMapperTest {

    @ParameterizedTest
    @EnumSource(WORKFLOW_DEFINITION_AUTH_ROLE.class)
    void workflowDefinitionRolesRoundTrip(WORKFLOW_DEFINITION_AUTH_ROLE role) {
        assertThat(AuthRoleMapper.toEntity(AuthRoleMapper.toProto(role))).isEqualTo(role);
    }

    @ParameterizedTest
    @EnumSource(TASK_DEFINITION_AUTH_ROLE.class)
    void taskDefinitionRolesRoundTrip(TASK_DEFINITION_AUTH_ROLE role) {
        assertThat(AuthRoleMapper.toEntity(AuthRoleMapper.toProto(role))).isEqualTo(role);
    }

    @ParameterizedTest
    @EnumSource(WORKFLOW_RUN_AUTH_ROLE.class)
    void workflowRunRolesRoundTrip(WORKFLOW_RUN_AUTH_ROLE role) {
        assertThat(AuthRoleMapper.toEntity(AuthRoleMapper.toProto(role))).isEqualTo(role);
    }

    @ParameterizedTest
    @EnumSource(TASK_RUN_AUTH_ROLE.class)
    void taskRunRolesRoundTrip(TASK_RUN_AUTH_ROLE role) {
        assertThat(AuthRoleMapper.toEntity(AuthRoleMapper.toProto(role))).isEqualTo(role);
    }

    @Test
    void mapsAcrossDifferentNamesAndOrdinals() {
        assertThat(AuthRoleMapper.toProto(WORKFLOW_RUN_AUTH_ROLE.MANAGER)).isEqualTo(WorkflowRunAuthRole.WORKFLOW_RUN_MANAGER);
        assertThat(AuthRoleMapper.toProto(TASK_RUN_AUTH_ROLE.ASSIGNEE)).isEqualTo(TaskRunAuthRole.TASK_RUN_ASSIGNEE);
        assertThat(AuthRoleMapper.toEntity(TaskDefinitionAuthRole.TASK_DEFINITION_CANDIDATE_ASSIGNEE))
                .isEqualTo(TASK_DEFINITION_AUTH_ROLE.CANDIDATE_ASSIGNEE);
    }

    @Test
    void nullEntityRoleMapsToUnspecified() {
        assertThat(AuthRoleMapper.toProto((WORKFLOW_DEFINITION_AUTH_ROLE) null)).isEqualTo(WorkflowDefinitionAuthRole.WORKFLOW_UNSPECIFIED);
        assertThat(AuthRoleMapper.toProto((TASK_DEFINITION_AUTH_ROLE) null)).isEqualTo(TaskDefinitionAuthRole.TASK_UNSPECIFIED);
        assertThat(AuthRoleMapper.toProto((WORKFLOW_RUN_AUTH_ROLE) null)).isEqualTo(WorkflowRunAuthRole.WORKFLOW_RUN_UNSPECIFIED);
        assertThat(AuthRoleMapper.toProto((TASK_RUN_AUTH_ROLE) null)).isEqualTo(TaskRunAuthRole.TASK_RUN_UNSPECIFIED);
    }

    @Test
    void unspecifiedOrNullProtoRoleIsRejected() {
        assertThatThrownBy(() -> AuthRoleMapper.toEntity(WorkflowDefinitionAuthRole.WORKFLOW_UNSPECIFIED))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Invalid role");
        assertThatThrownBy(() -> AuthRoleMapper.toEntity(TaskDefinitionAuthRole.UNRECOGNIZED))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuthRoleMapper.toEntity(WorkflowRunAuthRole.WORKFLOW_RUN_UNSPECIFIED))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuthRoleMapper.toEntity((TaskRunAuthRole) null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
