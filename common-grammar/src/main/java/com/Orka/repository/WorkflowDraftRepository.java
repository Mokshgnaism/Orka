package com.Orka.repository;

import com.Orka.entities.definition.WorkflowDraft;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkflowDraftRepository extends JpaRepository<WorkflowDraft, UUID> {
    record Summary(UUID id, String name, Instant updatedAt) {
    }

    @Query("SELECT new com.Orka.repository.WorkflowDraftRepository$Summary(d.id, d.name, d.updatedAt) FROM WorkflowDraft d WHERE d.owner = :owner ORDER BY d.updatedAt DESC")
    List<Summary> summaries(@org.springframework.data.repository.query.Param("owner") String owner);

    Optional<WorkflowDraft> findByIdAndOwner(UUID id, String owner);

    long countByOwner(String owner);
}
