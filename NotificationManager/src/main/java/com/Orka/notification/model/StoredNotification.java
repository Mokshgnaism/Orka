package com.Orka.notification.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/** A notification for one person. It waits here until they read it, and carries its own email. */
@Entity
@Table(name = "stored_notification",
        uniqueConstraints = @UniqueConstraint(name = "stored_notification_once", columnNames = {"username", "about"}),
        indexes = {@Index(name = "stored_notification_email", columnList = "nextEmailAt"), @Index(name = "stored_notification_task", columnList = "taskRunId")})
@Getter
@Setter
@NoArgsConstructor
public class StoredNotification {
    public static final String TASK_WAITING = "TASK_WAITING";
    public static final String RUN_COMPLETED = "RUN_COMPLETED";
    public static final String RUN_FAILED = "RUN_FAILED";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private String username;
    /** What happened, as a key: the same event delivered twice notifies once. */
    @Column(nullable = false)
    private String about;
    @Column(nullable = false)
    private String kind;
    @Column(columnDefinition = "text", nullable = false)
    private String title;
    @Column(columnDefinition = "text")
    private String message;
    /** Page of the frontend it leads to. */
    private String link;
    @Column(nullable = false)
    private Instant createdAt;
    private Instant readAt;

    /** Set for TASK_WAITING. */
    private UUID taskRunId;
    private UUID stateRunId;

    private String emailTo;
    /** When to send the email; null when there is none, or it is done with. */
    private Instant nextEmailAt;
    private int emailTries;
    private Instant emailedAt;

    /** Reminders sent after the first email. */
    @Column(nullable = false, columnDefinition = "integer not null default 0")
    private int reminders;
}
