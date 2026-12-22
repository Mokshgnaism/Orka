package com.Orka.repository;

import com.Orka.entities.runtime.ScriptExecution;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;
@Repository
public interface ScriptExecutionRepository extends JpaRepository<ScriptExecution, UUID> {
    boolean existsByStateRun_Id(UUID id);

    java.util.List<ScriptExecution> findByStateRun_IdOrderByAttemptNumber(UUID stateRunId);

    java.util.List<ScriptExecution> findByStateRun_TaskRun_IdOrderByStartedAt(UUID taskRunId);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("UPDATE ScriptExecution e SET e.heartbeatAt = :now, e.stdout = :stdout, e.stderr = :stderr WHERE e.id = :id AND e.isRunning = true")
    int beat(@org.springframework.data.repository.query.Param("id") UUID id, @org.springframework.data.repository.query.Param("now") java.time.Instant now,
             @org.springframework.data.repository.query.Param("stdout") String stdout, @org.springframework.data.repository.query.Param("stderr") String stderr);

    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("UPDATE ScriptExecution e SET e.isRunning = false, e.completedAt = :now, e.exitCode = -1, e.error = 'Orka stopped while the script was running' WHERE e.id = :id AND e.isRunning = true AND COALESCE(e.heartbeatAt, e.startedAt) < :before")
    int abandon(@org.springframework.data.repository.query.Param("id") UUID id, @org.springframework.data.repository.query.Param("before") java.time.Instant before, @org.springframework.data.repository.query.Param("now") java.time.Instant now);

    /** Attempts whose ScriptExecutor has not been heard of since the given time. */
    @org.springframework.data.jpa.repository.Query("SELECT e.id FROM ScriptExecution e WHERE e.isRunning = true AND COALESCE(e.heartbeatAt, e.startedAt) < :before")
    java.util.List<UUID> findAbandoned(@org.springframework.data.repository.query.Param("before") java.time.Instant before);
}
