package com.Orka.entities.condition.atomic;
import com.Orka.entities.condition.AtomicCondition;
import com.Orka.entities.condition.EvaluationContext;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.interfaces.Repository;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
@Getter
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@Setter
@Entity
@DiscriminatorValue("STATE_IN")
@ToString
public class StateInCondition
        extends AtomicCondition {


    private String taskDefinitionName;

    private String stateDefinitionName;

    @Override
    public boolean evaluate(
            EvaluationContext context,

            Repository taskRunRepository
    ) {
        return context.getWorkflowRun().getTaskRuns().stream()
                .filter(taskRun -> taskRun.getTaskDefinitionName().equals(taskDefinitionName))
                .anyMatch(taskRun -> stateDefinitionName != null && stateDefinitionName.equals(taskRun.getCurrentStateDefinitionName()));
    }

}