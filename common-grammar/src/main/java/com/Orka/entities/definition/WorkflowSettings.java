package com.Orka.entities.definition;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Pause and schedule of a workflow. They belong to its name, not to one version: publishing again keeps them. */
@Entity
@Table(name = "workflow_settings", uniqueConstraints = @UniqueConstraint(name = "workflow_settings_name", columnNames = {"creatorName", "name"}))
@Getter
@Setter
@NoArgsConstructor
public class WorkflowSettings {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private String creatorName;
    @Column(nullable = false)
    private String name;
    /** Nobody can start a paused workflow, and neither does its schedule. Runs that are going go on. */
    private boolean paused;
    /** Put away: paused, and only listed when asked for. Nothing is deleted. */
    @Column(nullable = false, columnDefinition = "boolean not null default false")
    private boolean archived;
    /** Five fields as in crontab; null when there is no schedule. */
    private String cron;
    private String zone;
    private Instant nextRunAt;
    /** Scheduled runs are started in this person's name. */
    private String scheduledBy;
    /** Why the last scheduled run could not be started. */
    @Column(columnDefinition = "text")
    private String problem;

    public WorkflowSettings(String creatorName, String name) {
        this.creatorName = creatorName;
        this.name = name;
    }
}
