package com.Orka.entities.runtime;

import com.Orka.ENUM.status.StateRunStatus;
import com.Orka.entities.definition.StateDefinition;
import jakarta.persistence.*;
import lombok.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
// Several services write different columns of this row; never write back unchanged (stale) ones.
@org.hibernate.annotations.DynamicUpdate
public class StateRun {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    private TaskRun taskRun;

    @ManyToOne(fetch = FetchType.LAZY)
    private StateDefinition stateDefinition;

    private StateRunStatus status;

    private Instant enteredAt;

    private Instant exitedAt;

    /** How often the task has been in this state. */
    private Integer visits;

    /** When the person's complete answer, or the script's result, arrived. Null while it is still awaited. */
    private Instant answeredAt;

    /** @return when the answer has to be there; null when there is no limit or nothing is awaited */
    public Instant dueAt() {
        Integer within = stateDefinition == null ? null : stateDefinition.getAnswerWithin();
        return within == null || within <= 0 || enteredAt == null || answeredAt != null ? null : enteredAt.plusSeconds(within);
    }

    /** When someone last sent (part of) an answer. Values the workflow filled in beforehand do not count as one. */
    private Instant inputProvidedAt;

    /** Whether the state's condition held when it was last checked. A visited state is entered again only when it turns true anew. */
    private Boolean conditionMet;

    /** What was answered the last time, when the state is entered again. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private JsonNode previousInput;

    /**
     * Actual runtime input.
     */

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private JsonNode input;

    /**
     * Actual runtime output.
     */

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private JsonNode output;

}
