package com.Orka.repository;

import com.Orka.entities.definition.WorkflowSettings;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkflowSettingsRepository extends JpaRepository<WorkflowSettings, UUID> {
    Optional<WorkflowSettings> findByCreatorNameAndName(String creatorName, String name);

    /** Locks one that is due. Another instance of the service skips it instead of starting the same run twice. */
    @Query(value = "SELECT * FROM workflow_settings WHERE cron IS NOT NULL AND NOT paused AND next_run_at <= :now ORDER BY next_run_at LIMIT 1 FOR UPDATE SKIP LOCKED", nativeQuery = true)
    Optional<WorkflowSettings> lockDue(@Param("now") Instant now);
}
