package com.Orka.authorization;

import com.Orka.entities.definition.TaskDefinition;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.repository.TaskDefinitionRepository;
import com.Orka.repository.TaskRunRepository;
import com.Orka.repository.WorkflowDefinitionRepository;
import com.Orka.repository.WorkflowRunRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Walks the entity graph around a resource and returns, per username, the roles they hold
 * tagged with where each role sits relative to that resource. Null links and null roles contribute nothing.
 */
@Component
public class HeldRoleCollector {

    private final WorkflowDefinitionRepository workflowDefinitionRepository;
    private final TaskDefinitionRepository taskDefinitionRepository;
    private final WorkflowRunRepository workflowRunRepository;
    private final TaskRunRepository taskRunRepository;

    public HeldRoleCollector(WorkflowDefinitionRepository workflowDefinitionRepository,
                             TaskDefinitionRepository taskDefinitionRepository,
                             WorkflowRunRepository workflowRunRepository,
                             TaskRunRepository taskRunRepository) {
        this.workflowDefinitionRepository = workflowDefinitionRepository;
        this.taskDefinitionRepository = taskDefinitionRepository;
        this.workflowRunRepository = workflowRunRepository;
        this.taskRunRepository = taskRunRepository;
    }

    /** Empty Optional when the resource does not exist. */
    public Optional<Map<String, List<HeldRole>>> rolesByUser(ResourceRef resource) {
        if (resource.id() == null) {
            return Optional.empty();
        }
        return switch (resource.type()) {
            case WORKFLOW_DEFINITION -> workflowDefinitionRepository.findById(resource.id()).map(this::forDefinition);
            case TASK_DEFINITION -> taskDefinitionRepository.findById(resource.id()).map(this::forTaskDefinition);
            case WORKFLOW_RUN -> workflowRunRepository.findById(resource.id()).map(this::forRun);
            case TASK_RUN -> taskRunRepository.findById(resource.id()).map(this::forTaskRun);
        };
    }

    private Map<String, List<HeldRole>> forDefinition(WorkflowDefinition definition) {
        Roles roles = new Roles();
        roles.addDefinition(Relation.SELF, definition);
        for (TaskDefinition task : nullSafe(definition.getTasks())) {
            roles.addTaskDefinition(Relation.CHILD_TASK_DEFINITION, task);
        }
        return roles.map;
    }

    private Map<String, List<HeldRole>> forTaskDefinition(TaskDefinition taskDefinition) {
        Roles roles = new Roles();
        roles.addTaskDefinition(Relation.SELF, taskDefinition);
        roles.addDefinition(Relation.DEFINITION, taskDefinition.getWorkflowDefinition());
        return roles.map;
    }

    private Map<String, List<HeldRole>> forRun(WorkflowRun run) {
        Roles roles = new Roles();
        roles.addRun(Relation.SELF, run);
        roles.addDefinition(Relation.DEFINITION, run.getWorkflowDefinition());
        return roles.map;
    }

    private Map<String, List<HeldRole>> forTaskRun(TaskRun taskRun) {
        Roles roles = new Roles();
        roles.add(Relation.SELF, taskRun.getAuthorizations(), a -> a.getUsername(), a -> Role.of(a.getAuthRole()));
        roles.addRun(Relation.RUN, taskRun.getWorkflowRun());
        roles.addTaskDefinition(Relation.TASK_DEFINITION_OF_RUN, taskRun.getTaskDefinition());
        if (taskRun.getWorkflowRun() != null) {
            roles.addDefinition(Relation.DEFINITION, taskRun.getWorkflowRun().getWorkflowDefinition());
        }
        return roles.map;
    }

    private static <T> Collection<T> nullSafe(Collection<T> items) {
        return items == null ? List.of() : items;
    }

    private static final class Roles {
        private final Map<String, List<HeldRole>> map = new HashMap<>();

        void addDefinition(Relation relation, WorkflowDefinition definition) {
            if (definition == null) {
                return;
            }
            put(definition.getCreatorName(), new HeldRole(relation, Role.WD_MANAGER));
            add(relation, definition.getAuthorizationList(), a -> a.getUsername(), a -> Role.of(a.getAuthRole()));
        }

        void addTaskDefinition(Relation relation, TaskDefinition taskDefinition) {
            if (taskDefinition != null) {
                add(relation, taskDefinition.getAuthorizations(), a -> a.getUsername(), a -> Role.of(a.getAuthRole()));
            }
        }

        void addRun(Relation relation, WorkflowRun run) {
            if (run != null) {
                add(relation, run.getAuthorizations(), a -> a.getUsername(), a -> Role.of(a.getAuthRole()));
            }
        }

        <A> void add(Relation relation, Collection<A> grants, Function<A, String> username, Function<A, Optional<Role>> role) {
            for (A grant : nullSafe(grants)) {
                role.apply(grant).ifPresent(r -> put(username.apply(grant), new HeldRole(relation, r)));
            }
        }

        private void put(String username, HeldRole heldRole) {
            if (username != null && !username.isBlank()) {
                map.computeIfAbsent(username, k -> new ArrayList<>()).add(heldRole);
            }
        }
    }
}
