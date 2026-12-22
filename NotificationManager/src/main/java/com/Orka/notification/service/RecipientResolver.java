package com.Orka.notification.service;

import com.Orka.authorization.Action;
import com.Orka.authorization.AuthorizationService;
import com.Orka.authorization.ResourceRef;
import com.Orka.notification.model.NotificationScope;
import com.Orka.repository.StateRunRepository;
import com.Orka.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Decides who receives a notification and who may publish one. Both answers come from the
 * authorization model: recipients are the users who may VIEW the resource, and publishing
 * requires VIEW on it. USER scope is a direct message to one existing user.
 */
@Service
public class RecipientResolver {
    private final AuthorizationService authorizationService;
    private final StateRunRepository stateRunRepository;
    private final UserRepository userRepository;

    public RecipientResolver(
            AuthorizationService authorizationService,
            StateRunRepository stateRunRepository,
            UserRepository userRepository) {
        this.authorizationService = authorizationService;
        this.stateRunRepository = stateRunRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public Set<String> resolve(NotificationScope scope, UUID resourceId, String recipientUsername) {
        if (scope == NotificationScope.USER) {
            return resolveSingleUser(recipientUsername);
        }
        return resourceRef(scope, resourceId)
                .map(ref -> authorizationService.usersWith(Action.VIEW, ref))
                .orElseGet(Set::of);
    }

    @Transactional(readOnly = true)
    public boolean userCanPublish(String username, NotificationScope scope, UUID resourceId, String recipientUsername) {
        if (username == null || username.isBlank()) {
            return false;
        }
        if (scope == NotificationScope.USER) {
            return username.equals(recipientUsername);
        }
        return resourceRef(scope, resourceId)
                .map(ref -> authorizationService.can(username, Action.VIEW, ref))
                .orElse(false);
    }

    /** The resource a scoped notification is about; a state run is governed by its task run. */
    private Optional<ResourceRef> resourceRef(NotificationScope scope, UUID resourceId) {
        if (resourceId == null) {
            return Optional.empty();
        }
        return switch (scope) {
            case WORKFLOW_RUN -> Optional.of(ResourceRef.workflowRun(resourceId));
            case TASK_RUN -> Optional.of(ResourceRef.taskRun(resourceId));
            case WORKFLOW_DEFINITION -> Optional.of(ResourceRef.workflowDefinition(resourceId));
            case TASK_DEFINITION -> Optional.of(ResourceRef.taskDefinition(resourceId));
            case STATE_RUN -> stateRunRepository.findById(resourceId)
                    .filter(stateRun -> stateRun.getTaskRun() != null && stateRun.getTaskRun().getId() != null)
                    .map(stateRun -> ResourceRef.taskRun(stateRun.getTaskRun().getId()));
            case USER -> Optional.empty();
        };
    }

    private Set<String> resolveSingleUser(String recipientUsername) {
        if (recipientUsername == null || recipientUsername.isBlank()) {
            return Set.of();
        }
        return userRepository.findByUsername(recipientUsername).isPresent()
                ? Set.of(recipientUsername)
                : Set.of();
    }
}
