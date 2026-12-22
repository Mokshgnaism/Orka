package com.Orka.entities.condition;

import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.WorkflowRun;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@AllArgsConstructor
@Getter
@Setter
@Builder
public class EvaluationContext {

    private WorkflowRun workflowRun;
    private WorkflowDefinition workflowDefinition;

    /** The run of a state, or null when the run has no such state. */
    public com.Orka.entities.runtime.StateRun stateRun(java.util.UUID taskDefinitionId, java.util.UUID stateDefinitionId) {
        return workflowRun.getTaskRuns().stream()
                .filter(taskRun -> taskRun.getTaskDefinition().getId().equals(taskDefinitionId))
                .flatMap(taskRun -> taskRun.getStateRuns().stream())
                .filter(stateRun -> stateRun.getStateDefinition().getId().equals(stateDefinitionId))
                .findFirst().orElse(null);
    }
}