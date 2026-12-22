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

    /**
     * Open runs in which something should have happened by the given time and did not, so a message was probably lost:
     * never started, nothing awaited any more, an answer or a script's result that led to nothing yet.
     * Runs that simply wait for someone are left out; there can be very many of them.
     */
    @Query(value = """
            WITH current AS (
                SELECT tr.workflow_run_id AS run, sr.id, sr.answered_at, sr.entered_at,
                       sd.internal_state = 'WAITING_FOR_INPUT' AS asks, s.id IS NOT NULL AS runs_script
                FROM workflow_run wr JOIN task_run tr ON tr.workflow_run_id = wr.id JOIN state_run sr ON sr.id = tr.current_state_run_id
                JOIN state_definition sd ON sd.id = sr.state_definition_id LEFT JOIN script_definition s ON s.state_definition_id = sd.id
                WHERE wr.status = 1 AND sd.internal_state NOT IN ('COMPLETED', 'ABORTED'))
            SELECT wr.id FROM workflow_run wr
            WHERE wr.status IN (0, 1) AND wr.started_at < :before
              AND (wr.status = 0
                OR NOT EXISTS (SELECT 1 FROM current c WHERE c.run = wr.id AND c.answered_at IS NULL AND (c.asks OR c.runs_script))
                OR EXISTS (SELECT 1 FROM current c WHERE c.run = wr.id AND c.answered_at < :before)
                OR EXISTS (SELECT 1 FROM current c JOIN script_execution e ON e.state_run_id = c.id
                           WHERE c.run = wr.id AND c.answered_at IS NULL AND NOT e.is_running AND e.completed_at < :before AND (e.visit IS NULL OR e.visit = c.entered_at)))
            ORDER BY wr.started_at LIMIT 1000
            """, nativeQuery = true)
    List<UUID> findUnsettled(@Param("before") java.time.Instant before);

    @Query("SELECT COUNT(wr) FROM WorkflowRun wr WHERE wr.workflowDefinition.name = :name AND wr.workflowDefinition.creatorName = :creator AND wr.scheduled = true AND wr.status IN (com.Orka.ENUM.status.WorkflowRunStatus.CREATED, com.Orka.ENUM.status.WorkflowRunStatus.RUNNING)")
    long countOpenScheduled(@Param("creator") String creator, @Param("name") String name);


    /**
     * The runs worth listing for a user: the newest ones, the newest few of every workflow however long ago they were,
     * and those that are not over. All of them would grow without end.
     * A superset of what the user may see; callers must still filter through AuthorizationService.
     */
    @Query(value = """
            WITH mine AS (
                SELECT wr.id FROM workflow_definition wd JOIN workflow_run wr ON wr.workflow_definition_id = wd.id WHERE wd.created_by = :username
                UNION SELECT a.workflow_run_id FROM workflow_run_authorization a WHERE a.username = :username
                UNION SELECT wr.id FROM workflow_definition_authorization a JOIN workflow_run wr ON wr.workflow_definition_id = a.workflow_definition_id WHERE a.username = :username),
            visible AS (
                SELECT wr.id, wr.started_at, wr.status, wd.created_by, wd.name
                FROM mine JOIN workflow_run wr ON wr.id = mine.id JOIN workflow_definition wd ON wd.id = wr.workflow_definition_id
                WHERE CAST(:name AS text) IS NULL OR wd.name = CAST(:name AS text) AND wd.created_by = CAST(:creator AS text))
            SELECT id FROM (
                SELECT id, status, row_number() OVER (ORDER BY started_at DESC) AS place,
                       row_number() OVER (PARTITION BY created_by, name ORDER BY started_at DESC) AS own
                FROM visible) ranked
            WHERE place <= :newest OR own <= 15 OR (status IN (0, 1) AND place <= 20 * :newest)
            """, nativeQuery = true)
    List<UUID> findListed(@Param("username") String username, @Param("creator") String creator, @Param("name") String name, @Param("newest") int newest);
}
