package com.Orka.repository;

import com.Orka.entities.runtime.StateRun;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;
@Repository
public interface StateRunRepository extends JpaRepository<StateRun, UUID> {
    /** States whose person has let the time pass. */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT sr.id FROM state_run sr JOIN task_run tr ON tr.current_state_run_id = sr.id JOIN workflow_run wr ON wr.id = tr.workflow_run_id
            JOIN state_definition sd ON sd.id = sr.state_definition_id
            WHERE wr.status = 1 AND sr.answered_at IS NULL AND sd.internal_state = 'WAITING_FOR_INPUT' AND sd.answer_within > 0
              AND sr.entered_at + make_interval(secs => sd.answer_within) <= :now
            """, nativeQuery = true)
    java.util.List<UUID> findOverdue(@org.springframework.data.repository.query.Param("now") java.time.Instant now);

    /** Scripts that should be running but were never started, for example because Kafka could not be reached. */
    @org.springframework.data.jpa.repository.Query("""
            SELECT sr.id FROM StateRun sr JOIN sr.taskRun tr JOIN tr.workflowRun wr JOIN sr.stateDefinition sd
            WHERE wr.status = com.Orka.ENUM.status.WorkflowRunStatus.RUNNING AND tr.currentStateRun = sr
              AND sr.status = com.Orka.ENUM.status.StateRunStatus.ACTIVE AND sr.answeredAt IS NULL AND sr.enteredAt < :before
              AND EXISTS (SELECT 1 FROM ScriptDefinition s WHERE s.stateDefinition = sd)
              AND NOT EXISTS (SELECT 1 FROM ScriptExecution e WHERE e.stateRun = sr AND (e.visit IS NULL OR e.visit = sr.enteredAt))
            """)
    java.util.List<UUID> findUnstartedScripts(@org.springframework.data.repository.query.Param("before") java.time.Instant before);

    @org.springframework.data.jpa.repository.Query("SELECT sr.taskRun.workflowRun.id FROM StateRun sr WHERE sr.id = :id")
    java.util.Optional<UUID> findWorkflowRunId(@org.springframework.data.repository.query.Param("id") UUID id);
}
