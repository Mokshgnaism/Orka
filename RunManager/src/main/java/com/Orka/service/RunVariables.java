package com.Orka.service;

import com.Orka.entities.runtime.WorkflowRun;
import com.Orka.internal.Variable;
import com.Orka.util.JsonUtility;
import com.fasterxml.jackson.databind.JsonNode;
import com.google.protobuf.Value;

import java.util.Map;

/** Gives a run other values than the defaults for the variables of its workflow. */
final class RunVariables {
    private RunVariables() {
    }

    /** @throws IllegalArgumentException for a variable the workflow does not have, or a value of another type */
    static void set(WorkflowRun run, Map<String, Value> values) {
        values.forEach((name, given) -> {
            Variable variable = run.getVariables().stream().filter(candidate -> candidate.getName().equals(name)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("this workflow has no variable \"" + name + "\""));
            JsonNode value = JsonUtility.translateFromProtobufValue(given);
            boolean fits = switch (variable.getVariableDefinition().getType()) {
                case STRING, ENUM -> value.isTextual();
                case INTEGER -> value.isNumber() && value.decimalValue().stripTrailingZeros().scale() <= 0;
                case BOOLEAN -> value.isBoolean();
                case JSON -> true;
            };
            if (!fits) {
                throw new IllegalArgumentException("the value of variable \"" + name + "\" must be of type " + variable.getVariableDefinition().getType());
            }
            variable.setValue(value);
        });
    }
}
