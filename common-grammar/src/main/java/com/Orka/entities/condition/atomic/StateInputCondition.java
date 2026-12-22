package com.Orka.entities.condition.atomic;

import com.Orka.entities.condition.AtomicCondition;
import com.Orka.ENUM.typeEnums.ComparisonOperator;
import com.Orka.entities.condition.EvaluationContext;
import com.Orka.entities.datareference.StateInputReference;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.interfaces.Repository;
import com.Orka.util.JsonUtility;
import jakarta.persistence.*;
import lombok.*;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.experimental.SuperBuilder;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.List;
import java.util.UUID;

@Getter
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@Setter
@Entity
@DiscriminatorValue("STATE_INPUT")
@ToString
@Slf4j
public class StateInputCondition
        extends AtomicCondition {


    @OneToOne(
            cascade = CascadeType.ALL,
            orphanRemoval = true
    )
    @JoinColumn(name = "reference_id")
    private StateInputReference reference;

    private ComparisonOperator operator;


    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private JsonNode expectedValue;


    @Override
    public boolean evaluate(EvaluationContext context, Repository repo) {
        StateRun stateRun = reference == null || reference.getStateDefinition() == null ? null
                : context.stateRun(reference.getTaskDefinitionId(), reference.getStateDefinition().getId());
        if (stateRun == null || awaitsAnswer(stateRun)) {
            return false;
        }
        return JsonUtility.compare(JsonUtility.getValue(stateRun.getInput(), reference.getJsonPath()), expectedValue, operator);
    }

    /** A form may be filled in beforehand. That is not an answer: the person must have been asked and have sent something. */
    private static boolean awaitsAnswer(StateRun stateRun) {
        boolean over = stateRun.getStatus() != com.Orka.ENUM.status.StateRunStatus.FAILED // nobody answered in time
                && (stateRun.getAnsweredAt() != null || stateRun.getExitedAt() != null);
        return stateRun.getStateDefinition().getInternalState() == com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE.WAITING_FOR_INPUT
                && stateRun.getInputProvidedAt() == null && !over;
    }
}