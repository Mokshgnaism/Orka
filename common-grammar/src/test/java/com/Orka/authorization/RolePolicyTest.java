package com.Orka.authorization;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static com.Orka.authorization.Action.*;
import static com.Orka.authorization.Relation.*;
import static com.Orka.authorization.ResourceType.*;
import static com.Orka.authorization.Role.*;
import static org.assertj.core.api.Assertions.assertThat;

class RolePolicyTest {

    static Stream<Arguments> matrix() {
        return Stream.of(
                Arguments.of(WORKFLOW_DEFINITION, SELF, WD_MANAGER, Set.of(VIEW, START_RUN, MANAGE_ACCESS)),
                Arguments.of(WORKFLOW_DEFINITION, SELF, WD_CONFIGURATOR, Set.of(VIEW, START_RUN)),
                Arguments.of(WORKFLOW_DEFINITION, SELF, WD_VIEWER, Set.of(VIEW)),
                Arguments.of(WORKFLOW_DEFINITION, CHILD_TASK_DEFINITION, TD_MANAGER, Set.of(VIEW)),
                Arguments.of(WORKFLOW_DEFINITION, CHILD_TASK_DEFINITION, TD_CONFIGURATOR, Set.of(VIEW)),
                Arguments.of(WORKFLOW_DEFINITION, CHILD_TASK_DEFINITION, TD_VIEWER, Set.of(VIEW)),
                Arguments.of(WORKFLOW_DEFINITION, CHILD_TASK_DEFINITION, TD_CANDIDATE_ASSIGNEE, Set.of(VIEW)),
                Arguments.of(ResourceType.TASK_DEFINITION, SELF, TD_MANAGER, Set.of(VIEW)),
                Arguments.of(ResourceType.TASK_DEFINITION, SELF, TD_CONFIGURATOR, Set.of(VIEW)),
                Arguments.of(ResourceType.TASK_DEFINITION, SELF, TD_VIEWER, Set.of(VIEW)),
                Arguments.of(ResourceType.TASK_DEFINITION, SELF, TD_CANDIDATE_ASSIGNEE, Set.of(VIEW)),
                Arguments.of(ResourceType.TASK_DEFINITION, DEFINITION, WD_MANAGER, Set.of(VIEW)),
                Arguments.of(ResourceType.TASK_DEFINITION, DEFINITION, WD_CONFIGURATOR, Set.of(VIEW)),
                Arguments.of(ResourceType.TASK_DEFINITION, DEFINITION, WD_VIEWER, Set.of(VIEW)),
                Arguments.of(WORKFLOW_RUN, SELF, WR_MANAGER, Set.of(VIEW, MANAGE_ACCESS)),
                Arguments.of(WORKFLOW_RUN, SELF, WR_CONFIGURATOR, Set.of(VIEW)),
                Arguments.of(WORKFLOW_RUN, DEFINITION, WD_MANAGER, Set.of(VIEW)),
                Arguments.of(TASK_RUN, SELF, TR_ASSIGNEE, Set.of(VIEW, PROVIDE_INPUT)),
                Arguments.of(TASK_RUN, SELF, TR_VIEWER, Set.of(VIEW)),
                Arguments.of(TASK_RUN, RUN, WR_MANAGER, Set.of(VIEW, PROVIDE_INPUT)),
                Arguments.of(TASK_RUN, RUN, WR_CONFIGURATOR, Set.of(VIEW)),
                Arguments.of(TASK_RUN, TASK_DEFINITION_OF_RUN, TD_CANDIDATE_ASSIGNEE, Set.of(VIEW, PROVIDE_INPUT)),
                Arguments.of(TASK_RUN, DEFINITION, WD_MANAGER, Set.of(VIEW))
        );
    }

    @ParameterizedTest
    @MethodSource("matrix")
    void grantsExactlyTheMatrixActions(ResourceType target, Relation relation, Role role, Set<Action> expected) {
        assertThat(RolePolicy.actions(target, List.of(new HeldRole(relation, role)))).isEqualTo(expected);
    }

    @Test
    void noRolesGrantNothing() {
        assertThat(RolePolicy.actions(TASK_RUN, List.of())).isEmpty();
    }

    @Test
    void definitionViewerAndConfiguratorDoNotSeeOtherUsersRuns() {
        for (Role role : List.of(WD_VIEWER, WD_CONFIGURATOR)) {
            assertThat(RolePolicy.actions(WORKFLOW_RUN, List.of(new HeldRole(DEFINITION, role)))).isEmpty();
            assertThat(RolePolicy.actions(TASK_RUN, List.of(new HeldRole(DEFINITION, role)))).isEmpty();
        }
    }

    @Test
    void taskDefinitionViewerGetsNothingOnTaskRuns() {
        assertThat(RolePolicy.actions(TASK_RUN, List.of(new HeldRole(TASK_DEFINITION_OF_RUN, TD_VIEWER)))).isEmpty();
    }

    @Test
    void roleAtUnlistedRelationGrantsNothing() {
        assertThat(RolePolicy.actions(WORKFLOW_RUN, List.of(new HeldRole(SELF, TR_ASSIGNEE)))).isEmpty();
        assertThat(RolePolicy.actions(WORKFLOW_DEFINITION, List.of(new HeldRole(SELF, WR_MANAGER)))).isEmpty();
    }

    @Test
    void multipleRolesUnion() {
        assertThat(RolePolicy.actions(TASK_RUN, List.of(
                new HeldRole(SELF, TR_VIEWER),
                new HeldRole(TASK_DEFINITION_OF_RUN, TD_CANDIDATE_ASSIGNEE))))
                .isEqualTo(Set.of(VIEW, PROVIDE_INPUT));
    }
}
