package com.Orka.entities.condition.atomic;

import com.Orka.entities.condition.AtomicCondition;
import com.Orka.ENUM.typeEnums.ComparisonOperator;
import com.Orka.entities.condition.EvaluationContext;
import com.Orka.entities.datareference.StateOutputReference;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.interfaces.Repository;
import com.Orka.util.JsonUtility;
import jakarta.persistence.*;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import lombok.*;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;
@Getter
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@Setter
@Entity
@DiscriminatorValue("STATE_OUTPUT")
@ToString
public class StateOutputCondition extends AtomicCondition {

    @OneToOne(
            cascade = CascadeType.ALL,
            orphanRemoval = true
    )
    @JoinColumn(name = "reference_id")
    private StateOutputReference reference;

    private ComparisonOperator operator;


    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private JsonNode expectedValue;

    @Override
    public boolean evaluate(
            EvaluationContext context,
            Repository repo
    ) {

        StateRun stateRun = reference == null || reference.getStateDefinition() == null ? null
                : context.stateRun(reference.getTaskDefinitionId(), reference.getStateDefinition().getId());
        return stateRun != null
                && JsonUtility.compare(JsonUtility.getValue(stateRun.getOutput(), reference.getJsonPath()), expectedValue, operator);
    }

}
