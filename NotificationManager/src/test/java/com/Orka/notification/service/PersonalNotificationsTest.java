package com.Orka.notification.service;

import com.Orka.ENUM.AuthEnums.TASK_DEFINITION_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.TASK_RUN_AUTH_ROLE;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE;
import com.Orka.authorization.Action;
import com.Orka.authorization.AuthorizationService;
import com.Orka.authorization.ResourceRef;
import com.Orka.entities.authorization.TaskDefinitionAuthorization;
import com.Orka.entities.authorization.TaskRunAuthorization;
import com.Orka.entities.definition.StateDefinition;
import com.Orka.entities.definition.TaskDefinition;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.notification.email.NotificationMailer;
import com.Orka.notification.model.StoredNotification;
import com.Orka.notification.websocket.NotificationSessionRegistry;
import com.Orka.repository.*;
import com.Orka.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PersonalNotificationsTest {

    private final StoredNotificationRepository notifications = mock(StoredNotificationRepository.class);
    private final StateRunRepository stateRuns = mock(StateRunRepository.class);
    private final WorkflowRunRepository workflowRuns = mock(WorkflowRunRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AuthorizationService authorization = mock(AuthorizationService.class);
    private final JavaMailSender mail = mock(JavaMailSender.class);
    private final PersonalNotifications service = new PersonalNotifications(
            notifications, stateRuns, workflowRuns, users, authorization, mock(NotificationSessionRegistry.class), true);
    private final NotificationMailer mailer = new NotificationMailer(notifications, stateRuns, mail, users,
            new TransactionTemplate(mock(PlatformTransactionManager.class)), "orka@orka.test", "http://orka.test", java.time.Duration.ofHours(24));

    private final Map<String, StoredNotification> stored = new LinkedHashMap<>();
    private final WorkflowRun run = new WorkflowRun();
    private final TaskRun taskRun = new TaskRun();
    private final StateRun asking = new StateRun();

    @BeforeEach
    void setUp() {
        when(mail.createMimeMessage()).thenAnswer(call -> new MimeMessage((jakarta.mail.Session) null));
        when(notifications.save(any())).thenAnswer(call -> {
            StoredNotification n = call.getArgument(0);
            n.setId(UUID.randomUUID());
            stored.put(n.getUsername() + "|" + n.getAbout(), n);
            return n;
        });
        when(notifications.findByUsernameAndAbout(anyString(), anyString())).thenAnswer(call ->
                Optional.ofNullable(stored.get(call.getArgument(0) + "|" + call.getArgument(1))));
        when(notifications.findByTaskRunIdAndReadAtIsNull(any())).thenAnswer(call -> stored.values().stream()
                .filter(n -> call.getArgument(0).equals(n.getTaskRunId()) && n.getReadAt() == null).toList());
        when(notifications.findByTaskRunId(any())).thenAnswer(call -> stored.values().stream()
                .filter(n -> call.getArgument(0).equals(n.getTaskRunId())).toList());
        doAnswer(call -> stored.values().remove(call.<StoredNotification>getArgument(0))).when(notifications).delete(any());
        when(notifications.findById(any())).thenAnswer(call -> stored.values().stream().filter(n -> n.getId().equals(call.getArgument(0))).findFirst());
        when(notifications.dueEmails(any())).thenAnswer(call -> stored.values().stream()
                .filter(n -> n.getNextEmailAt() != null && !n.getNextEmailAt().isAfter(call.getArgument(0))).map(StoredNotification::getId).toList());
        when(users.findByUsername(anyString())).thenAnswer(call ->
                Optional.of(User.builder().username(call.getArgument(0)).email(call.getArgument(0) + "@orka.test").build()));

        WorkflowDefinition definition = new WorkflowDefinition();
        definition.setName("Expenses");
        run.setId(UUID.randomUUID());
        run.setWorkflowDefinition(definition);
        run.setStatus(WorkflowRunStatus.RUNNING);
        run.setStartedBy("boss");
        run.setTaskRuns(new ArrayList<>(List.of(taskRun)));
        TaskDefinition taskDefinition = new TaskDefinition();
        TaskDefinitionAuthorization candidate = new TaskDefinitionAuthorization();
        candidate.setUsername("carl");
        candidate.setAuthRole(TASK_DEFINITION_AUTH_ROLE.CANDIDATE_ASSIGNEE);
        taskDefinition.setAuthorizations(new ArrayList<>(List.of(candidate)));
        taskRun.setId(UUID.randomUUID());
        taskRun.setWorkflowRun(run);
        taskRun.setTaskDefinition(taskDefinition);
        taskRun.setTaskDefinitionName("Approve");
        taskRun.setAuthorizations(new ArrayList<>(List.of(new TaskRunAuthorization(UUID.randomUUID(), taskRun, "ann", TASK_RUN_AUTH_ROLE.ASSIGNEE))));
        StateDefinition state = new StateDefinition();
        state.setName("Ask");
        state.setInternalState(ORKA_INTERNAL_STATE.WAITING_FOR_INPUT);
        asking.setId(UUID.randomUUID());
        asking.setStateDefinition(state);
        asking.setTaskRun(taskRun);
        asking.setEnteredAt(Instant.now());
        taskRun.setCurrentStateRun(asking);

        when(stateRuns.findById(asking.getId())).thenReturn(Optional.of(asking));
        when(workflowRuns.findById(run.getId())).thenReturn(Optional.of(run));
        when(authorization.usersWith(Action.PROVIDE_INPUT, ResourceRef.taskRun(taskRun.getId()))).thenReturn(new LinkedHashSet<>(List.of("ann", "carl", "boss")));
        when(authorization.usersWith(Action.MANAGE_ACCESS, ResourceRef.workflowRun(run.getId()))).thenReturn(Set.of("boss"));
    }

    private List<String> emailed() {
        return stored.values().stream().filter(n -> n.getEmailTo() != null).map(StoredNotification::getUsername).toList();
    }

    @Test
    void everyoneWhoMayAnswerIsToldOnceButOnlyAssigneesAndCandidatesAreEmailed() {
        service.taskWaiting(asking.getId());
        service.taskWaiting(asking.getId());

        assertThat(stored.values()).extracting(StoredNotification::getUsername).containsExactly("ann", "carl", "boss");
        assertThat(emailed()).containsExactly("ann", "carl");
        mailer.sendDue();
        mailer.sendDue();
        verify(mail, times(2)).send(any(MimeMessage.class));
    }

    @Test
    void askingTheSameThingAgainLaterIsANewWait() {
        service.taskWaiting(asking.getId());
        asking.setEnteredAt(asking.getEnteredAt().plusSeconds(60));
        service.taskWaiting(asking.getId());
        assertThat(stored).hasSize(6);
    }

    @Test
    void someoneWhoTurnedEmailsOffIsOnlyToldInTheApp() {
        when(users.findByUsername("ann")).thenReturn(Optional.of(User.builder().username("ann").email("ann@orka.test").taskEmails(false).build()));
        service.taskWaiting(asking.getId());
        assertThat(emailed()).containsExactly("carl");
    }

    @Test
    void anAnswerClearsTheNotificationsAndTheUnsentEmails() {
        service.taskWaiting(asking.getId());
        asking.setAnsweredAt(Instant.now());
        service.taskAnswered(taskRun.getId());

        assertThat(stored.values()).allMatch(n -> n.getReadAt() != null);
        mailer.sendDue();
        verify(mail, never()).send(any(MimeMessage.class));
    }

    @Test
    void anEmailWaitingToBeSentIsDroppedWhenTheTaskWasDoneMeanwhile() {
        service.taskWaiting(asking.getId());
        asking.setAnsweredAt(Instant.now());
        mailer.sendDue();
        verify(mail, never()).send(any(MimeMessage.class));
        assertThat(stored.values()).allMatch(n -> n.getNextEmailAt() == null);
    }

    @Test
    void aFailedEmailIsTriedAgainLater() {
        doThrow(new MailSendException("down")).when(mail).send(any(MimeMessage.class));
        service.taskWaiting(asking.getId());
        mailer.sendDue();
        assertThat(stored.values()).filteredOn(n -> n.getEmailTo() != null)
                .allSatisfy(n -> assertThat(n.getNextEmailAt()).isAfter(Instant.now()));
    }

    @Test
    void whoeverStartedAStoppedRunIsToldWhyAndEmailed() {
        run.setStatus(WorkflowRunStatus.FAILED);
        run.setStatusReason("Task \"Approve\" stopped at \"Ask\": no condition leads on from there.");
        service.runFinished(run.getId());

        StoredNotification told = stored.values().iterator().next();
        assertThat(told.getUsername()).isEqualTo("boss");
        assertThat(told.getMessage()).contains("no condition leads on");
        assertThat(told.getEmailTo()).isEqualTo("boss@orka.test");
    }

    @Test
    void aCompletedRunIsToldInTheAppOnly() {
        run.setStatus(WorkflowRunStatus.COMPLETED);
        service.runFinished(run.getId());
        assertThat(stored).hasSize(1);
        assertThat(emailed()).isEmpty();
    }

    @Test
    void someoneWhoDoesNotAnswerIsRemindedThreeTimesAtMost() throws Exception {
        service.taskWaiting(asking.getId());
        for (int day = 0; day < 6; day++) {
            mailer.sendDue();
            stored.values().stream().filter(n -> n.getNextEmailAt() != null).forEach(n -> {
                assertThat(n.getNextEmailAt()).isAfter(Instant.now().plusSeconds(23 * 3600));
                n.setNextEmailAt(Instant.now().minusSeconds(1));
            });
        }
        org.mockito.ArgumentCaptor<MimeMessage> sent = org.mockito.ArgumentCaptor.forClass(MimeMessage.class);
        long people = stored.values().stream().filter(n -> n.getEmailTo() != null).count();
        verify(mail, times((int) people * 4)).send(sent.capture());
        int reminders = 0;
        for (MimeMessage message : sent.getAllValues()) {
            if (message.getSubject().startsWith("Reminder: ")) reminders++;
        }
        assertThat(reminders).isEqualTo((int) people * 3);
    }

    private void assignTo(String username) {
        taskRun.setAuthorizations(new ArrayList<>(List.of(new TaskRunAuthorization(UUID.randomUUID(), taskRun, username, TASK_RUN_AUTH_ROLE.ASSIGNEE))));
        when(authorization.usersWith(Action.PROVIDE_INPUT, ResourceRef.taskRun(taskRun.getId()))).thenReturn(new LinkedHashSet<>(List.of(username, "carl", "boss")));
        service.taskWaiting(asking.getId());
    }

    private void aDayLater() {
        stored.values().stream().filter(n -> n.getNextEmailAt() != null).forEach(n -> n.setNextEmailAt(Instant.now().minusSeconds(1)));
        clearInvocations(mail);
        mailer.sendDue();
    }

    @Test
    void turningEmailsOffAlsoStopsTheRemindersThatWereComing() {
        service.taskWaiting(asking.getId());
        mailer.sendDue();
        for (String name : List.of("ann", "carl")) {
            when(users.findByUsername(name)).thenReturn(Optional.of(User.builder().username(name).email(name + "@orka.test").taskEmails(false).build()));
        }
        aDayLater();
        verify(mail, never()).send(any(MimeMessage.class));
    }

    @Test
    void whoeverTheTaskWasTakenFromHearsNoMoreOfIt() throws Exception {
        service.taskWaiting(asking.getId());
        mailer.sendDue();
        assignTo("dora");
        assertThat(stored.values()).extracting(StoredNotification::getUsername).containsExactlyInAnyOrder("carl", "boss", "dora");
        aDayLater();
        verify(mail, times(2)).send(any(MimeMessage.class));
        assignTo("ann");
        assertThat(stored.values()).filteredOn(n -> n.getUsername().equals("ann")).singleElement().satisfies(n -> assertThat(n.getNextEmailAt()).isNotNull());
    }

    @Test
    void aManagerWhoIsGivenTheTaskLaterIsEmailedTooUntilItIsTakenAway() {
        service.taskWaiting(asking.getId());
        assertThat(emailed()).doesNotContain("boss");
        assignTo("boss");
        assertThat(emailed()).contains("boss");
        mailer.sendDue();
        assignTo("dora");
        aDayLater();
        verify(mail, times(2)).send(any(MimeMessage.class)); // carl and dora
    }
}
