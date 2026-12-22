package com.Orka.repository;

import com.Orka.entities.runtime.StateRun;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;
@Repository
public interface StateRunRepository extends JpaRepository<StateRun, UUID> {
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
