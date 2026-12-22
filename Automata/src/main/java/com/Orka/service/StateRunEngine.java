package com.Orka.service;

import com.Orka.entities.definition.InputDefinition;
import com.Orka.entities.bindings.InputBinding;
import com.Orka.entities.condition.EvaluationContext;
import com.Orka.entities.runtime.StateRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.util.JsonUtility;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
@Service
public class StateRunEngine {
    public void updateInput(StateRun stateRun){
        InputDefinition inputDefinition = stateRun.getStateDefinition().getInputDefinition();
        if(inputDefinition == null || inputDefinition.getBindings() == null)
            return;
        WorkflowRun workflowRun = stateRun.getTaskRun().getWorkflowRun();
        EvaluationContext evaluationContext = new EvaluationContext(workflowRun,workflowRun.getWorkflowDefinition());
        JsonNode input = stateRun.getInput() == null ? null : stateRun.getInput().deepCopy();
        for (InputBinding inputBinding : inputDefinition.getBindings()) {
            JsonNode value = inputBinding.getSource().getValue(evaluationContext);
            // The source is not available yet; do not overwrite existing input with null.
            if(value == null)
                continue;
            input = JsonUtility.setValue(input,inputBinding.getDestinationJsonPath(),value);
        }
        stateRun.setInput(input);
    }
}
