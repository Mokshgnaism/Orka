package com.Orka.notification.email;

import com.Orka.notification.model.StoredNotification;
import com.Orka.notification.service.PersonalNotifications;
import com.Orka.repository.StateRunRepository;
import com.Orka.repository.StoredNotificationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Sends the queued emails, again later when that fails, and not at all once the task is done. */
@Slf4j
@Service
public class NotificationMailer {
    static final int MAX_TRIES = 6;
    static final int MAX_REMINDERS = 3;

    private final StoredNotificationRepository notifications;
    private final StateRunRepository stateRuns;
    private final JavaMailSender sender;
    private final TransactionTemplate transactions;
    private final String from;
    private final String orkaUrl;
    /** How long after an email the next reminder follows; zero for never. */
    private final Duration remindAfter;

    public NotificationMailer(StoredNotificationRepository notifications, StateRunRepository stateRuns, JavaMailSender sender,
                              TransactionTemplate transactions, @Value("${notification.mail.from}") String from,
                              @Value("${notification.orka-url}") String orkaUrl,
                              @Value("${notification.remind-after:24h}") Duration remindAfter) {
        this.remindAfter = remindAfter;
        this.notifications = notifications;
        this.stateRuns = stateRuns;
        this.sender = sender;
        this.transactions = transactions;
        this.from = from;
        this.orkaUrl = orkaUrl;
    }

    @Scheduled(fixedDelay = 5000)
    public void sendDue() {
        for (UUID id : notifications.dueEmails(Instant.now())) {
            // Each on its own, so that one failure does not undo the others.
            transactions.executeWithoutResult(status -> notifications.findById(id).ifPresent(this::send));
        }
    }

    void send(StoredNotification notification) {
        if (notification.getNextEmailAt() == null) {
            return;
        }
        boolean outdated = notification.getKind().equals(StoredNotification.TASK_WAITING)
                && !PersonalNotifications.isWaiting(stateRuns.findById(notification.getStateRunId()).orElse(null));
        if (outdated) {
            notification.setNextEmailAt(null);
            return;
        }
        try {
            sender.send(message(notification));
            notification.setEmailedAt(Instant.now());
            notification.setEmailTries(0);
            // Someone who has not answered is reminded, a few times. The check above ends it once the task is done.
            boolean remind = notification.getKind().equals(StoredNotification.TASK_WAITING) && remindAfter.isPositive() && notification.getReminders() < MAX_REMINDERS;
            notification.setNextEmailAt(remind ? Instant.now().plus(remindAfter) : null);
            notification.setReminders(notification.getReminders() + 1);
        } catch (MailException e) {
            int tries = notification.getEmailTries() + 1;
            notification.setEmailTries(tries);
            notification.setNextEmailAt(tries >= MAX_TRIES ? null : Instant.now().plus(Duration.ofMinutes(1L << (tries - 1))));
            log.warn("Email for notification {} failed on try {} of {}: {}", notification.getId(), tries, MAX_TRIES, e.getMessage());
        }
    }

    /** No task data in here: email is not private. */
    private SimpleMailMessage message(StoredNotification notification) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(notification.getEmailTo());
        // Names are typed by people; a line break in one must not reach the subject.
        message.setSubject((notification.getReminders() > 0 ? "Reminder: " : "") + notification.getTitle().replaceAll("\\s+", " "));
        message.setText("""
                %s
                %s

                Open it in Orka: %s%s

                You can turn these emails off in Orka's settings.
                """.formatted(notification.getTitle(), notification.getMessage() == null ? "" : notification.getMessage(), orkaUrl, notification.getLink()));
        return message;
    }
}
