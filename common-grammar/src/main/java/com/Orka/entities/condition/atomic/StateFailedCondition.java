package com.Orka.entities.condition.atomic;

import com.Orka.ENUM.status.StateRunStatus;
import com.Orka.entities.condition.AtomicCondition;
import com.Orka.entities.condition.EvaluationContext;
import com.Orka.interfaces.Repository;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

/**
 * True once the script of the given state has failed and used up its retries, or the person it asked did not answer in time.
 * Stays true after the task moves on.
 */
@Getter
@Setter
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Entity
@DiscriminatorValue("STATE_FAILED")
@ToString
public class StateFailedCondition extends AtomicCondition {

    private String taskDefinitionName;

    private String stateDefinitionName;

    @Override
    public boolean evaluate(EvaluationContext context, Repository repo) {
        return context.getWorkflowRun().getTaskRuns().stream()
                .filter(taskRun -> taskRun.getTaskDefinitionName().equals(taskDefinitionName))
                .flatMap(taskRun -> taskRun.getStateRuns().stream())
                .filter(stateRun -> stateRun.getStateDefinition().getName().equals(stateDefinitionName))
                .anyMatch(stateRun -> stateRun.getStatus() == StateRunStatus.FAILED);
    }
}
