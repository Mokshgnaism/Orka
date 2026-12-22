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

    /** Two people may change them for the first time at the same moment. */
    @org.springframework.data.jpa.repository.Modifying
    @Query(value = "INSERT INTO workflow_settings (id, creator_name, name, paused, archived) VALUES (gen_random_uuid(), :creator, :name, false, false) ON CONFLICT (creator_name, name) DO NOTHING", nativeQuery = true)
    void createIfMissing(@Param("creator") String creator, @Param("name") String name);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM WorkflowSettings s WHERE s.creatorName = :creator AND s.name = :name")
    Optional<WorkflowSettings> findForUpdate(@Param("creator") String creator, @Param("name") String name);

    /** Locks one that is due. Another instance of the service skips it instead of starting the same run twice. */
    @Query(value = "SELECT * FROM workflow_settings WHERE cron IS NOT NULL AND NOT paused AND next_run_at <= :now ORDER BY next_run_at LIMIT 1 FOR UPDATE SKIP LOCKED", nativeQuery = true)
    Optional<WorkflowSettings> lockDue(@Param("now") Instant now);
}
