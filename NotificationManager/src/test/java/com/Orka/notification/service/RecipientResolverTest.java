package com.Orka.notification.service;

import com.Orka.authorization.Action;
import com.Orka.authorization.AuthorizationService;
import com.Orka.authorization.ResourceRef;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.notification.model.NotificationScope;
import com.Orka.repository.StateRunRepository;
import com.Orka.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RecipientResolverTest {

    @Mock
    private AuthorizationService authorizationService;
    @Mock
    private StateRunRepository stateRunRepository;
    @Mock
    private UserRepository userRepository;

    private RecipientResolver resolver;
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        resolver = new RecipientResolver(authorizationService, stateRunRepository, userRepository);
    }

    @Test
    void workflowRunRecipientsAreExactlyTheUsersWhoMayViewIt() {
        when(authorizationService.usersWith(Action.VIEW, ResourceRef.workflowRun(id))).thenReturn(Set.of("owner", "bob"));

        assertThat(resolver.resolve(NotificationScope.WORKFLOW_RUN, id, null)).containsExactlyInAnyOrder("owner", "bob");
    }

    @Test
    void eachResourceScopeMapsToItsResourceRef() {
        when(authorizationService.usersWith(Action.VIEW, ResourceRef.taskRun(id))).thenReturn(Set.of("t"));
        when(authorizationService.usersWith(Action.VIEW, ResourceRef.workflowDefinition(id))).thenReturn(Set.of("wd"));
        when(authorizationService.usersWith(Action.VIEW, ResourceRef.taskDefinition(id))).thenReturn(Set.of("td"));

        assertThat(resolver.resolve(NotificationScope.TASK_RUN, id, null)).containsExactly("t");
        assertThat(resolver.resolve(NotificationScope.WORKFLOW_DEFINITION, id, null)).containsExactly("wd");
        assertThat(resolver.resolve(NotificationScope.TASK_DEFINITION, id, null)).containsExactly("td");
    }

    @Test
    void stateRunResolvesThroughItsTaskRun() {
        UUID taskRunId = UUID.randomUUID();
        TaskRun taskRun = mock(TaskRun.class);
        when(taskRun.getId()).thenReturn(taskRunId);
        StateRun stateRun = mock(StateRun.class);
        when(stateRun.getTaskRun()).thenReturn(taskRun);
        when(stateRunRepository.findById(id)).thenReturn(Optional.of(stateRun));
        when(authorizationService.usersWith(Action.VIEW, ResourceRef.taskRun(taskRunId))).thenReturn(Set.of("carol"));

        assertThat(resolver.resolve(NotificationScope.STATE_RUN, id, null)).containsExactly("carol");
    }

    @Test
    void missingStateRunHasNoRecipients() {
        when(stateRunRepository.findById(id)).thenReturn(Optional.empty());

        assertThat(resolver.resolve(NotificationScope.STATE_RUN, id, null)).isEmpty();
        verifyNoInteractions(authorizationService);
    }

    @Test
    void userScopeStillTargetsAnExistingUser() {
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(mock(com.Orka.user.User.class)));

        assertThat(resolver.resolve(NotificationScope.USER, null, "alice")).containsExactly("alice");
        assertThat(resolver.resolve(NotificationScope.USER, null, " ")).isEmpty();
    }

    @Test
    void publishingRequiresViewOnTheResource() {
        when(authorizationService.can("bob", Action.VIEW, ResourceRef.workflowRun(id))).thenReturn(true);
        when(authorizationService.can("mallory", Action.VIEW, ResourceRef.workflowRun(id))).thenReturn(false);

        assertThat(resolver.userCanPublish("bob", NotificationScope.WORKFLOW_RUN, id, null)).isTrue();
        assertThat(resolver.userCanPublish("mallory", NotificationScope.WORKFLOW_RUN, id, null)).isFalse();
    }

    @Test
    void publishingIsDeniedForBlankActorAndUserScopeIsSelfOnly() {
        assertThat(resolver.userCanPublish(" ", NotificationScope.WORKFLOW_RUN, id, null)).isFalse();
        assertThat(resolver.userCanPublish("alice", NotificationScope.USER, null, "alice")).isTrue();
        assertThat(resolver.userCanPublish("alice", NotificationScope.USER, null, "bob")).isFalse();
        verifyNoInteractions(authorizationService);
    }

    @Test
    void publishingToAMissingStateRunIsDenied() {
        when(stateRunRepository.findById(id)).thenReturn(Optional.empty());

        assertThat(resolver.userCanPublish("bob", NotificationScope.STATE_RUN, id, null)).isFalse();
        verifyNoInteractions(authorizationService);
    }
}
