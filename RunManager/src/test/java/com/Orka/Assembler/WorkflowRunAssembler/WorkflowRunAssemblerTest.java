package com.Orka.Assembler.WorkflowRunAssembler;

import com.Orka.ENUM.AuthEnums.TASK_RUN_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.WORKFLOW_RUN_AUTH_ROLE;
import com.Orka.apiContract.generated.TaskRunAuthRole;
import com.Orka.apiContract.generated.TaskRunAuthorization;
import com.Orka.apiContract.generated.TotalAuthForOneTaskRun;
import com.Orka.apiContract.generated.WorkflowRunAuthRole;
import com.Orka.apiContract.generated.WorkflowRunAuthorization;
import com.Orka.entities.definition.TaskDefinition;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.WorkflowRun;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowRunAssemblerTest {

    private WorkflowDefinition definition;

    @BeforeEach
    void setUp() {
        TaskDefinition task = new TaskDefinition();
        task.setId(UUID.randomUUID());
        task.setName("approval-task");
        task.setStates(new ArrayList<>());
        definition = new WorkflowDefinition();
        definition.setId(UUID.randomUUID());
        definition.setTasks(new ArrayList<>(List.of(task)));
        definition.setVariableDefinitions(new ArrayList<>());
    }

    private static WorkflowRunAuthorization runGrant(String user, WorkflowRunAuthRole role) {
        return WorkflowRunAuthorization.newBuilder().setUsername(user).setAuthRole(role).build();
    }

    private static TotalAuthForOneTaskRun taskGrants(String taskName, String user, TaskRunAuthRole role) {
        return TotalAuthForOneTaskRun.newBuilder().setName(taskName)
                .addTaskRunAuthorizations(TaskRunAuthorization.newBuilder().setUsername(user).setAuthRole(role)).build();
    }

    @Test
    void starterBecomesRunManagerExactlyOnce() {
        WorkflowRun run = WorkflowRunAssembler.assemble(definition,
                List.of(runGrant("bob", WorkflowRunAuthRole.WORKFLOW_RUN_MANAGER),
                        runGrant("carol", WorkflowRunAuthRole.WORKFLOW_RUN_CONFIGURATOR)),
                List.of(), "bob");

        assertThat(run.getAuthorizations())
                .extracting(a -> a.getUsername(), a -> a.getAuthRole())
                .containsExactlyInAnyOrder(
                        Tuple.tuple("bob", WORKFLOW_RUN_AUTH_ROLE.MANAGER),
                        Tuple.tuple("carol", WORKFLOW_RUN_AUTH_ROLE.CONFIGURATOR));
        assertThat(run.getAuthorizations()).allMatch(a -> a.getWorkflowRun() == run);
    }

    @Test
    void duplicateTaskRunGrantsCollapse() {
        WorkflowRun run = WorkflowRunAssembler.assemble(definition, List.of(),
                List.of(taskGrants("approval-task", "dave", TaskRunAuthRole.TASK_RUN_ASSIGNEE),
                        taskGrants("approval-task", "dave", TaskRunAuthRole.TASK_RUN_ASSIGNEE)),
                "bob");

        assertThat(run.getTaskRuns().getFirst().getAuthorizations())
                .extracting(a -> a.getUsername(), a -> a.getAuthRole())
                .containsExactly(Tuple.tuple("dave", TASK_RUN_AUTH_ROLE.ASSIGNEE));
    }

    @Test
    void unknownTaskNameIsRejected() {
        assertThatThrownBy(() -> WorkflowRunAssembler.assemble(definition, List.of(),
                List.of(taskGrants("nope", "dave", TaskRunAuthRole.TASK_RUN_ASSIGNEE)), "bob"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("nope");
    }

    @Test
    void blankGrantUsernameIsRejected() {
        assertThatThrownBy(() -> WorkflowRunAssembler.assemble(definition,
                List.of(runGrant(" ", WorkflowRunAuthRole.WORKFLOW_RUN_MANAGER)), List.of(), "bob"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unspecifiedRoleIsRejected() {
        assertThatThrownBy(() -> WorkflowRunAssembler.assemble(definition,
                List.of(runGrant("carol", WorkflowRunAuthRole.WORKFLOW_RUN_UNSPECIFIED)), List.of(), "bob"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
