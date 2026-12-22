package com.Orka.entities.runtime;

import com.Orka.entities.definition.ScriptDefinition;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;
@Builder
@Entity
@Getter
@Setter
@AllArgsConstructor
// One row per attempt; the same attempt can never be started twice.
@Table(uniqueConstraints = @UniqueConstraint(name = "uk_script_execution_attempt", columnNames = {"state_run_id", "attempt_number"}))
public class ScriptExecution {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    private StateRun stateRun;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "script_definition_id")
    private ScriptDefinition scriptDefinition;

    private boolean isRunning ;

    private Integer attemptNumber;

    private Instant startedAt;

    private Instant completedAt;

    private Integer exitCode;

    /** Why the attempt failed, in words. Blank when it did not. */
    @Column(columnDefinition = "text")
    private String error;

    /** {@link StateRun#getEnteredAt()} of the visit this attempt belongs to: a state entered again runs its script again. */
    private Instant visit;

    /** Refreshed while the attempt runs. When it stops, the ScriptExecutor that ran it is gone. */
    private Instant heartbeatAt;

    @Column(columnDefinition = "text")

    private String stdout;
    @Column(columnDefinition = "text")
    private String stderr;

    public ScriptExecution() {

    }
}
