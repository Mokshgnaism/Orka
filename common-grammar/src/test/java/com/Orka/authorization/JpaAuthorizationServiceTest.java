package com.Orka.authorization;

import com.Orka.ENUM.AuthEnums.TASK_DEFINITION_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.TASK_RUN_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.WORKFLOW_DEFINITION_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.WORKFLOW_RUN_AUTH_ROLE;
import com.Orka.entities.authorization.TaskDefinitionAuthorization;
import com.Orka.entities.authorization.TaskRunAuthorization;
import com.Orka.entities.authorization.WorkflowDefinitionAuthorization;
import com.Orka.entities.authorization.WorkflowRunAuthorization;
import com.Orka.entities.definition.TaskDefinition;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.repository.TaskDefinitionRepository;
import com.Orka.repository.TaskRunRepository;
import com.Orka.repository.WorkflowDefinitionRepository;
import com.Orka.repository.WorkflowRunRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.Orka.authorization.Action.*;
import static com.Orka.authorization.ResourceRef.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Fixture: definition "approval" created by owner (no grant row), VIEWER alice;
 * task definition with CANDIDATE_ASSIGNEE carol and a legacy null-role grant;
 * run with WorkflowRun MANAGER bob; task run with TaskRun VIEWER dave;
 * an orphan task run (no run, no task definition) with ASSIGNEE erin.
 */
class JpaAuthorizationServiceTest {

    private final WorkflowDefinitionRepository definitions = mock(WorkflowDefinitionRepository.class);
    private final TaskDefinitionRepository taskDefinitions = mock(TaskDefinitionRepository.class);
    private final WorkflowRunRepository runs = mock(WorkflowRunRepository.class);
    private final TaskRunRepository taskRuns = mock(TaskRunRepository.class);

    private AuthorizationService service;

    private WorkflowDefinition definition;
    private TaskDefinition taskDefinition;
    private WorkflowRun run;
    private TaskRun taskRun;
    private TaskRun orphanTaskRun;

    @BeforeEach
    void setUp() {
        definition = new WorkflowDefinition();
        definition.setId(UUID.randomUUID());
        definition.setCreatorName("owner");
        definition.setAuthorizationList(new ArrayList<>(List.of(
                WorkflowDefinitionAuthorization.builder().username("alice").authRole(WORKFLOW_DEFINITION_AUTH_ROLE.VIEWER).build())));

        taskDefinition = new TaskDefinition();
        taskDefinition.setId(UUID.randomUUID());
        taskDefinition.setWorkflowDefinition(definition);
        taskDefinition.setAuthorizations(new ArrayList<>(List.of(
                TaskDefinitionAuthorization.builder().username("carol").authRole(TASK_DEFINITION_AUTH_ROLE.CANDIDATE_ASSIGNEE).build(),
                TaskDefinitionAuthorization.builder().username("ghost").authRole(null).build())));
        definition.setTasks(new ArrayList<>(List.of(taskDefinition)));

        run = new WorkflowRun();
        run.setId(UUID.randomUUID());
        run.setWorkflowDefinition(definition);
        run.setAuthorizations(new ArrayList<>(List.of(
                WorkflowRunAuthorization.builder().username("bob").authRole(WORKFLOW_RUN_AUTH_ROLE.MANAGER).build())));

        taskRun = new TaskRun();
        taskRun.setId(UUID.randomUUID());
        taskRun.setWorkflowRun(run);
        taskRun.setTaskDefinition(taskDefinition);
        taskRun.setAuthorizations(new ArrayList<>(List.of(
                new TaskRunAuthorization(UUID.randomUUID(), taskRun, "dave", TASK_RUN_AUTH_ROLE.VIEWER))));
        run.setTaskRuns(new ArrayList<>(List.of(taskRun)));

        orphanTaskRun = new TaskRun();
        orphanTaskRun.setId(UUID.randomUUID());
        orphanTaskRun.setAuthorizations(new ArrayList<>(List.of(
                new TaskRunAuthorization(UUID.randomUUID(), orphanTaskRun, "erin", TASK_RUN_AUTH_ROLE.ASSIGNEE))));

        when(definitions.findById(any())).thenReturn(Optional.empty());
        when(taskDefinitions.findById(any())).thenReturn(Optional.empty());
        when(runs.findById(any())).thenReturn(Optional.empty());
        when(taskRuns.findById(any())).thenReturn(Optional.empty());
        when(definitions.findById(definition.getId())).thenReturn(Optional.of(definition));
        when(taskDefinitions.findById(taskDefinition.getId())).thenReturn(Optional.of(taskDefinition));
        when(runs.findById(run.getId())).thenReturn(Optional.of(run));
        when(taskRuns.findById(taskRun.getId())).thenReturn(Optional.of(taskRun));
        when(taskRuns.findById(orphanTaskRun.getId())).thenReturn(Optional.of(orphanTaskRun));

        service = new JpaAuthorizationService(new HeldRoleCollector(definitions, taskDefinitions, runs, taskRuns));
    }

    @Test
    void creatorWithoutGrantRowIsDefinitionManager() {
        assertThat(service.actions("owner", workflowDefinition(definition.getId())))
                .isEqualTo(Set.of(VIEW, START_RUN, MANAGE_ACCESS));
        assertThat(service.can("owner", VIEW, workflowRun(run.getId()))).isTrue();
        assertThat(service.can("owner", VIEW, taskRun(taskRun.getId()))).isTrue();
        assertThat(service.can("owner", PROVIDE_INPUT, taskRun(taskRun.getId()))).isFalse();
    }

    @Test
    void definitionViewerCannotSeeAnotherUsersRun() {
        assertThat(service.can("alice", VIEW, workflowDefinition(definition.getId()))).isTrue();
        assertThat(service.can("alice", VIEW, workflowRun(run.getId()))).isFalse();
        assertThatThrownBy(() -> service.require("alice", VIEW, workflowRun(run.getId())))
                .isInstanceOfSatisfying(AuthorizationException.class,
                        e -> assertThat(e.reason()).isEqualTo(AuthorizationException.Reason.NOT_FOUND));
    }

    @Test
    void runManagerCanProvideInputButNotStartRuns() {
        assertThat(service.can("bob", PROVIDE_INPUT, taskRun(taskRun.getId()))).isTrue();
        assertThatThrownBy(() -> service.require("bob", START_RUN, workflowDefinition(definition.getId())))
                .isInstanceOfSatisfying(AuthorizationException.class,
                        e -> assertThat(e.statusCode()).isEqualTo(404));
    }

    @Test
    void candidateAssigneeWorksOnTaskRunsAndSeesDefinitionButNotRun() {
        assertThat(service.actions("carol", taskRun(taskRun.getId()))).isEqualTo(Set.of(VIEW, PROVIDE_INPUT));
        assertThat(service.can("carol", VIEW, workflowDefinition(definition.getId()))).isTrue();
        assertThat(service.can("carol", VIEW, workflowRun(run.getId()))).isFalse();
    }

    @Test
    void taskRunViewerIsForbiddenToProvideInput() {
        assertThat(service.can("dave", VIEW, taskRun(taskRun.getId()))).isTrue();
        assertThatThrownBy(() -> service.require("dave", PROVIDE_INPUT, taskRun(taskRun.getId())))
                .isInstanceOfSatisfying(AuthorizationException.class, e -> {
                    assertThat(e.reason()).isEqualTo(AuthorizationException.Reason.FORBIDDEN);
                    assertThat(e.statusCode()).isEqualTo(403);
                });
    }

    @Test
    void strangerBlankUserAndUnknownResourceGetNothing() {
        assertThat(service.actions("mallory", taskRun(taskRun.getId()))).isEmpty();
        assertThat(service.actions("", workflowDefinition(definition.getId()))).isEmpty();
        assertThat(service.actions(null, workflowDefinition(definition.getId()))).isEmpty();
        assertThatThrownBy(() -> service.require("owner", VIEW, workflowRun(UUID.randomUUID())))
                .isInstanceOfSatisfying(AuthorizationException.class,
                        e -> assertThat(e.reason()).isEqualTo(AuthorizationException.Reason.NOT_FOUND));
    }

    @Test
    void nullRoleGrantsAndBrokenLinksAreIgnored() {
        assertThat(service.actions("ghost", taskDefinition(taskDefinition.getId()))).isEmpty();
        assertThat(service.actions("erin", taskRun(orphanTaskRun.getId()))).isEqualTo(Set.of(VIEW, PROVIDE_INPUT));
        assertThat(service.usersWith(VIEW, taskRun(orphanTaskRun.getId()))).containsExactly("erin");
    }

    @Test
    void usersWithListsEveryoneThePolicyAllows() {
        assertThat(service.usersWith(VIEW, taskRun(taskRun.getId()))).containsExactlyInAnyOrder("owner", "bob", "carol", "dave");
        assertThat(service.usersWith(VIEW, workflowRun(run.getId()))).containsExactlyInAnyOrder("owner", "bob");
        assertThat(service.usersWith(VIEW, taskDefinition(taskDefinition.getId()))).containsExactlyInAnyOrder("owner", "alice", "carol");
        assertThat(service.usersWith(VIEW, workflowRun(UUID.randomUUID()))).isEmpty();
    }

    @Test
    void filterVisibleKeepsOnlyViewableItems() {
        assertThat(service.filterVisible("alice", ResourceType.WORKFLOW_RUN, List.of(run), WorkflowRun::getId)).isEmpty();
        assertThat(service.filterVisible("bob", ResourceType.WORKFLOW_RUN, List.of(run), WorkflowRun::getId)).containsExactly(run);
    }
}
