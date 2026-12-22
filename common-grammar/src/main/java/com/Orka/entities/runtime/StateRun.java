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

    @ManyToOne(fetch = FetchType.LAZY,cascade = CascadeType.ALL)
    private TaskRun taskRun;

    @ManyToOne(fetch = FetchType.LAZY,cascade =  CascadeType.ALL)
    private StateDefinition stateDefinition;

    private StateRunStatus status;

    private Instant enteredAt;

    private Instant exitedAt;

    /** When the person's complete answer, or the script's result, arrived. Null while it is still awaited. */
    private Instant answeredAt;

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
