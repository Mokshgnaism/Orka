package com.Orka.entities.runtime;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** One line in the history of a run. Only ever added to. */
@Entity
@Table(name = "run_event", indexes = @Index(name = "run_event_run", columnList = "workflowRunId, at"))
@Getter
@Setter
@NoArgsConstructor
public class RunEvent {
    public enum Kind { STARTED, ENTERED, ANSWERED, SCRIPT_RETRIED, SCRIPT_FINISHED, SCRIPT_FAILED, TIMED_OUT, TASK_RETRIED, ASSIGNED, COMPLETED, FAILED, STOPPED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID workflowRunId;
    private UUID taskRunId;
    /** Stored by name in a column without a check, so that kinds can be added later. */
    @Column(nullable = false, length = 32)
    private String kind;
    private String taskName;
    private String stateName;
    /** The person who did it; null when Orka did. */
    private String actor;
    @Column(columnDefinition = "text")
    private String message;
    @Column(nullable = false)
    private Instant at;

    public static RunEvent of(Kind kind, WorkflowRun run, String actor, String message) {
        RunEvent event = new RunEvent();
        event.kind = kind.name();
        event.workflowRunId = run.getId();
        event.actor = actor;
        event.message = message;
        event.at = Instant.now();
        return event;
    }

    public static RunEvent of(Kind kind, StateRun stateRun, String actor, String message) {
        TaskRun taskRun = stateRun.getTaskRun();
        RunEvent event = of(kind, taskRun.getWorkflowRun(), actor, message);
        event.taskRunId = taskRun.getId();
        event.taskName = taskRun.getTaskDefinitionName();
        event.stateName = stateRun.getStateDefinition().getName();
        return event;
    }
}
