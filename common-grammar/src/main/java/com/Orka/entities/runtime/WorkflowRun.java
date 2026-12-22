package com.Orka.entities.runtime;

import com.Orka.ENUM.status.WorkflowRunStatus;
import com.Orka.entities.authorization.WorkflowRunAuthorization;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.internal.Variable;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Getter
@Entity
// Several services write different columns of this row; never write back unchanged (stale) ones.
@org.hibernate.annotations.DynamicUpdate
@AllArgsConstructor
@NoArgsConstructor
@Setter
@Builder
public class WorkflowRun {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workflow_definition_id")
    private WorkflowDefinition workflowDefinition;

    private WorkflowRunStatus status;

    private Instant startedAt;

    /** Username of the person who started the run. */
    private String startedBy;

    /** Started by its schedule rather than by hand. Null in older runs. */
    private Boolean scheduled;

    private Instant completedAt;

    /** Why the run ended, when that is not simply its completed or failed condition. */
    @Column(columnDefinition = "text")
    private String statusReason;

    /**
     * Runtime values of workflow variables.
     */
    @OneToMany(fetch = FetchType.LAZY,mappedBy = "workflowRun",cascade = CascadeType.ALL)
    private List<Variable> variables;

    /**
     * Runtime instances of every task.
     */
    @OneToMany(fetch = FetchType.LAZY,mappedBy = "workflowRun",cascade = CascadeType.ALL)
    private List<TaskRun> taskRuns;

    @OneToMany(fetch = FetchType.LAZY,mappedBy = "workflowRun",cascade = CascadeType.ALL)
    private List<WorkflowRunAuthorization> authorizations;
}
