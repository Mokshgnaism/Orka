package com.Orka.repository;

import com.Orka.entities.definition.WorkflowDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;
@Repository
public interface WorkflowDefinitionRepository extends JpaRepository<WorkflowDefinition, UUID> {
    @Query("""
    SELECT wd
    FROM WorkflowDefinition wd
    JOIN wd.authorizationList auth
    WHERE auth.username = :username
    """)
    List<WorkflowDefinition> findAuthorizedWorkflows(@Param("username") String username);

    /** The newest version comes first. Definitions from before creation times were kept count as the oldest. */
    @Query("SELECT wd FROM WorkflowDefinition wd WHERE wd.creatorName = :creator AND wd.name = :name ORDER BY wd.createdAt DESC NULLS LAST, wd.version DESC")
    List<WorkflowDefinition> findVersions(@Param("creator") String creator, @Param("name") String name);

    /** Superset of definitions a user may see; callers must still filter through AuthorizationService. */
    @Query("""
    SELECT DISTINCT wd
    FROM WorkflowDefinition wd
    LEFT JOIN wd.authorizationList auth
    LEFT JOIN wd.tasks td
    LEFT JOIN td.authorizations tdAuth
    WHERE wd.creatorName = :username
       OR auth.username = :username
       OR tdAuth.username = :username
    """)
    List<WorkflowDefinition> findVisibleCandidates(@Param("username") String username);
}
