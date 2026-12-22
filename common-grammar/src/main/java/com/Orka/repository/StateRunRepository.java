package com.Orka.repository;

import com.Orka.entities.runtime.StateRun;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;
@Repository
public interface StateRunRepository extends JpaRepository<StateRun, UUID> {
    @org.springframework.data.jpa.repository.Query("SELECT sr.taskRun.workflowRun.id FROM StateRun sr WHERE sr.id = :id")
    java.util.Optional<UUID> findWorkflowRunId(@org.springframework.data.repository.query.Param("id") UUID id);
}
