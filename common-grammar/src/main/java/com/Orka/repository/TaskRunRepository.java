package com.Orka.repository;

import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;
@Repository
public interface TaskRunRepository extends JpaRepository<TaskRun, UUID> {
    @Query("SELECT tr.workflowRun.id FROM TaskRun tr WHERE tr.id = :id")
    java.util.Optional<UUID> findWorkflowRunId(@Param("id") UUID id);

    /** One statement, so it cannot overwrite what another service is writing to the row. */
    @Modifying
    @Query("UPDATE TaskRun tr SET tr.retryCount = COALESCE(tr.retryCount, 0) + 1 WHERE tr.id = "
            + "(SELECT sr.taskRun.id FROM StateRun sr WHERE sr.id = :stateRunId)")
    void incrementRetryCount(@Param("stateRunId") UUID stateRunId);

    TaskRun findByWorkflowRunAndTaskDefinition_Id(WorkflowRun workflowRun, UUID taskDefinitionId);


    /** The tasks worth listing, chosen by their runs as in {@link WorkflowRunRepository#findListed}. */
    @Query(value = """
            WITH mine AS (
                SELECT tr.id FROM workflow_definition wd JOIN workflow_run wr ON wr.workflow_definition_id = wd.id JOIN task_run tr ON tr.workflow_run_id = wr.id WHERE wd.created_by = :username
                UNION SELECT a.task_run_id FROM task_run_authorization a WHERE a.username = :username
                UNION SELECT tr.id FROM task_definition_authorization a JOIN task_run tr ON tr.task_definition_id = a.task_definition_id WHERE a.username = :username
                UNION SELECT tr.id FROM workflow_run_authorization a JOIN task_run tr ON tr.workflow_run_id = a.workflow_run_id WHERE a.username = :username
                UNION SELECT tr.id FROM workflow_definition_authorization a JOIN workflow_run wr ON wr.workflow_definition_id = a.workflow_definition_id JOIN task_run tr ON tr.workflow_run_id = wr.id WHERE a.username = :username),
            visible AS (
                SELECT tr.id, wr.id AS run, wr.started_at, wr.status, wd.created_by, wd.name
                FROM mine JOIN task_run tr ON tr.id = mine.id JOIN workflow_run wr ON wr.id = tr.workflow_run_id JOIN workflow_definition wd ON wd.id = wr.workflow_definition_id
                WHERE CAST(:name AS text) IS NULL OR wd.name = CAST(:name AS text) AND wd.created_by = CAST(:creator AS text))
            SELECT id FROM (
                SELECT id, status, dense_rank() OVER (ORDER BY started_at DESC, run) AS place,
                       dense_rank() OVER (PARTITION BY created_by, name ORDER BY started_at DESC, run) AS own
                FROM visible) ranked
            WHERE place <= :newest OR own <= 15 OR (status IN (0, 1) AND place <= 20 * :newest)
            """, nativeQuery = true)
    List<UUID> findListed(@Param("username") String username, @Param("creator") String creator, @Param("name") String name, @Param("newest") int newest);
}
