package com.Orka.repository;

import com.Orka.entities.runtime.WorkflowRun;
import io.grpc.stub.StreamObserver;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;
@Repository
public interface WorkflowRunRepository extends JpaRepository<WorkflowRun, UUID> {
    /** Locks the run so that events for the same run are processed one at a time. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT wr FROM WorkflowRun wr WHERE wr.id = :id")
    java.util.Optional<WorkflowRun> findByIdForUpdate(@Param("id") UUID id);

    /** Runs that are not over. Looking at one again is harmless and picks up whatever a lost message left undone. */
    @Query("SELECT wr.id FROM WorkflowRun wr WHERE wr.status IN (com.Orka.ENUM.status.WorkflowRunStatus.CREATED, com.Orka.ENUM.status.WorkflowRunStatus.RUNNING) AND wr.startedAt < :before ORDER BY wr.startedAt")
    List<UUID> findOpen(@Param("before") java.time.Instant before);

    @Query("SELECT COUNT(wr) FROM WorkflowRun wr WHERE wr.workflowDefinition.name = :name AND wr.workflowDefinition.creatorName = :creator AND wr.scheduled = true AND wr.status IN (com.Orka.ENUM.status.WorkflowRunStatus.CREATED, com.Orka.ENUM.status.WorkflowRunStatus.RUNNING)")
    long countOpenScheduled(@Param("creator") String creator, @Param("name") String name);

    @Query("""
SELECT DISTINCT wr
FROM WorkflowRun wr
JOIN wr.workflowDefinition wd
LEFT JOIN wr.authorizations runAuth
LEFT JOIN wd.authorizationList defAuth
WHERE runAuth.username = :username
   OR defAuth.username = :username
   OR wd.creatorName = :username
""")
    List<WorkflowRun>findAuthorizedWorkflowRuns(@Param("username")String username);
}
