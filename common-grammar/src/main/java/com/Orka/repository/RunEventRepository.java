package com.Orka.repository;

import com.Orka.entities.runtime.RunEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RunEventRepository extends JpaRepository<RunEvent, UUID> {
    /** The newest; a run that loops for months has too many to show. */
    List<RunEvent> findTop500ByWorkflowRunIdOrderByAtDesc(UUID workflowRunId);
}
