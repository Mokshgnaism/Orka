package com.Orka.notification.service;

import com.Orka.ENUM.AuthEnums.TASK_DEFINITION_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.TASK_RUN_AUTH_ROLE;
import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE;
import com.Orka.authorization.Action;
import com.Orka.authorization.AuthorizationService;
import com.Orka.authorization.ResourceRef;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.notification.model.StoredNotification;
import com.Orka.notification.websocket.NotificationSessionRegistry;
import com.Orka.repository.StateRunRepository;
import com.Orka.repository.StoredNotificationRepository;
import com.Orka.repository.UserRepository;
import com.Orka.repository.WorkflowRunRepository;
import com.Orka.user.User;
import com.Orka.util.AfterCommit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Decides who is told what, and stores it. Emails are only queued here; {@link com.Orka.notification.email.NotificationMailer} sends them. */
@Service
public class PersonalNotifications {
    private final StoredNotificationRepository notifications;
    private final StateRunRepository stateRuns;
    private final WorkflowRunRepository workflowRuns;
    private final UserRepository users;
    private final AuthorizationService authorization;
    private final NotificationSessionRegistry sessions;
    private final boolean mailEnabled;

    public PersonalNotifications(StoredNotificationRepository notifications, StateRunRepository stateRuns,
                                 WorkflowRunRepository workflowRuns, UserRepository users, AuthorizationService authorization,
                                 NotificationSessionRegistry sessions, @Value("${notification.mail.enabled:false}") boolean mailEnabled) {
        this.notifications = notifications;
        this.stateRuns = stateRuns;
        this.workflowRuns = workflowRuns;
        this.users = users;
        this.authorization = authorization;
        this.sessions = sessions;
        this.mailEnabled = mailEnabled;
    }

    /** Everyone who may answer is notified; only those the task was given to are emailed, not its managers. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void taskWaiting(UUID stateRunId) {
        StateRun stateRun = stateRuns.findById(stateRunId).orElse(null);
        if (!isWaiting(stateRun)) {
            return;
        }
        TaskRun taskRun = stateRun.getTaskRun();
        Set<String> assigned = assigned(taskRun);
        String about = "waiting:" + stateRunId + ":" + stateRun.getEnteredAt();
        Set<String> allowed = authorization.usersWith(Action.PROVIDE_INPUT, ResourceRef.taskRun(taskRun.getId()));
        // Given to someone else meanwhile: whoever had it cannot even open it any more.
        for (StoredNotification earlier : notifications.findByTaskRunId(taskRun.getId())) {
            if (about.equals(earlier.getAbout()) && !allowed.contains(earlier.getUsername())) {
                notifications.delete(earlier);
                nudge(earlier.getUsername());
            }
        }
        for (String username : allowed) {
            StoredNotification notification = new StoredNotification();
            notification.setKind(StoredNotification.TASK_WAITING);
            notification.setAbout(about);
            notification.setTitle("\"" + taskRun.getTaskDefinitionName() + "\" is waiting for you");
            notification.setMessage("Step \"" + stateRun.getStateDefinition().getName() + "\" of " + name(taskRun.getWorkflowRun()) + within(stateRun.getStateDefinition().getAnswerWithin()));
            notification.setLink("/tasks/" + taskRun.getId());
            notification.setTaskRunId(taskRun.getId());
            notification.setStateRunId(stateRunId);
            add(username, notification, assigned.contains(username));
        }
    }

    /** Not the time itself: what time it is depends on where the reader is. */
    static String within(Integer seconds) {
        if (seconds == null || seconds <= 0) {
            return "";
        }
        long count = seconds >= 172_800 ? seconds / 86_400 : seconds >= 7_200 ? seconds / 3_600 : Math.max(1, seconds / 60);
        String unit = seconds >= 172_800 ? "day" : seconds >= 7_200 ? "hour" : "minute";
        return ". It has to be answered within " + count + " " + unit + (count == 1 ? "" : "s");
    }

    /** Once one person has answered, the others need not look any more. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void taskAnswered(UUID taskRunId) {
        for (StoredNotification notification : notifications.findByTaskRunIdAndReadAtIsNull(taskRunId)) {
            if (!isWaiting(stateRuns.findById(notification.getStateRunId()).orElse(null))) {
                notification.setReadAt(Instant.now());
                notification.setNextEmailAt(null);
                nudge(notification.getUsername());
            }
        }
    }

    /** The managers of the run are told; whoever started it also gets an email when it did not complete. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void runFinished(UUID workflowRunId) {
        WorkflowRun run = workflowRuns.findById(workflowRunId).orElse(null);
        if (run == null || run.getStatus() == WorkflowRunStatus.CREATED || run.getStatus() == WorkflowRunStatus.RUNNING) {
            return;
        }
        boolean failed = run.getStatus() == WorkflowRunStatus.FAILED;
        run.getTaskRuns().forEach(taskRun -> taskAnswered(taskRun.getId()));
        boolean expected = run.getStatus() == WorkflowRunStatus.CANCELLED // someone's own doing
                || run.getStatus() == WorkflowRunStatus.COMPLETED && Boolean.TRUE.equals(run.getScheduled()); // happens all the time
        if (expected) {
            return;
        }
        for (String username : authorization.usersWith(Action.MANAGE_ACCESS, ResourceRef.workflowRun(workflowRunId))) {
            StoredNotification notification = new StoredNotification();
            notification.setKind(failed ? StoredNotification.RUN_FAILED : StoredNotification.RUN_COMPLETED);
            // A failed run can be retried and end once more.
            notification.setAbout("finished:" + workflowRunId + (run.getCompletedAt() == null ? "" : ":" + run.getCompletedAt()));
            notification.setTitle(name(run) + (failed ? " stopped before its end" : " is complete"));
            notification.setMessage(!failed ? null : run.getStatusReason() != null ? run.getStatusReason() : "It reached the point where it counts as failed.");
            notification.setLink("/runs/" + workflowRunId);
            add(username, notification, failed && username.equals(run.getStartedBy()));
        }
    }

    /** What someone has read, or left unread for long, is of no use to anyone. */
    @org.springframework.scheduling.annotation.Scheduled(initialDelay = 600_000, fixedDelay = 86_400_000)
    @Transactional
    public void forgetOld() {
        Instant now = Instant.now();
        notifications.deleteOld(now.minus(java.time.Duration.ofDays(30)), now.minus(java.time.Duration.ofDays(180)));
    }

    /** True while the person's answer is still wanted. */
    public static boolean isWaiting(StateRun stateRun) {
        if (stateRun == null || stateRun.getAnsweredAt() != null
                || stateRun.getStateDefinition().getInternalState() != ORKA_INTERNAL_STATE.WAITING_FOR_INPUT) {
            return false;
        }
        TaskRun taskRun = stateRun.getTaskRun();
        WorkflowRunStatus status = taskRun.getWorkflowRun().getStatus();
        return (status == WorkflowRunStatus.CREATED || status == WorkflowRunStatus.RUNNING)
                && taskRun.getCurrentStateRun() != null && taskRun.getCurrentStateRun().getId().equals(stateRun.getId());
    }

    /** Those the task was given to, or meant for. */
    public static Set<String> assigned(TaskRun taskRun) {
        Set<String> usernames = new HashSet<>();
        taskRun.getAuthorizations().stream()
                .filter(grant -> grant.getAuthRole() == TASK_RUN_AUTH_ROLE.ASSIGNEE)
                .forEach(grant -> usernames.add(grant.getUsername()));
        taskRun.getTaskDefinition().getAuthorizations().stream()
                .filter(grant -> grant.getAuthRole() == TASK_DEFINITION_AUTH_ROLE.CANDIDATE_ASSIGNEE)
                .forEach(grant -> usernames.add(grant.getUsername()));
        return usernames;
    }

    private void add(String username, StoredNotification notification, boolean alsoByEmail) {
        StoredNotification told = notifications.findByUsernameAndAbout(username, notification.getAbout()).orElse(null);
        // A manager of the run who was told already may be given the task only now.
        if (told != null && (!alsoByEmail || told.getEmailTo() != null)) {
            return;
        }
        if (told != null) {
            notification = told;
            notification.setReadAt(null);
        } else {
            notification.setUsername(username);
            notification.setCreatedAt(Instant.now());
        }
        User user = users.findByUsername(username).orElse(null);
        if (alsoByEmail && mailEnabled && user != null && user.getEmail() != null && user.wantsTaskEmails()) {
            notification.setEmailTo(user.getEmail());
            notification.setNextEmailAt(Instant.now());
        }
        notifications.save(notification);
        nudge(username);
    }

    /** Tells the person's open pages to fetch their notifications again. */
    private void nudge(String username) {
        AfterCommit.run(() -> sessions.sendToUsers(Set.of(username), "{\"type\":\"notifications.changed\"}"));
    }

    private static String name(WorkflowRun run) {
        return "\"" + run.getWorkflowDefinition().getName() + "\"";
    }
}
