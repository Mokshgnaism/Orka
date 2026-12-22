package com.Orka.assembler.utilResolver;

import com.Orka.entities.bindings.InputBinding;
import com.Orka.entities.condition.AtomicCondition;
import com.Orka.entities.condition.Condition;
import com.Orka.entities.condition.atomic.*;
import com.Orka.entities.datareference.*;
import com.Orka.entities.definition.Secret;
import com.Orka.entities.definition.StateDefinition;
import com.Orka.entities.definition.TaskDefinition;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.internal.VariableDefinition;
import com.Orka.util.ConditionEngine;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.HashSet;
import java.util.Set;

/**
 * Refuses definitions that could only fail later, in the middle of a run: names that refer to nothing, conditions
 * that cannot be evaluated. Runs after {@link WorkflowReferenceResolver}.
 */
public final class DefinitionValidator {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Set<String> states = new HashSet<>();
    private final Set<String> variables = new HashSet<>();

    private DefinitionValidator() {
    }

    /** @throws IllegalArgumentException with a message for the author of the definition */
    public static void validate(WorkflowDefinition definition) {
        new DefinitionValidator().check(definition);
    }

    private void check(WorkflowDefinition definition) {
        named(definition.getName(), "The workflow");
        for (VariableDefinition variable : definition.getVariableDefinitions()) {
            named(variable.getName(), "A variable");
            variables.add(variable.getName());
        }
        for (TaskDefinition task : definition.getTasks()) {
            named(task.getName(), "A task");
            for (StateDefinition state : task.getStates()) {
                named(state.getName(), "A state of task '" + task.getName() + "'");
                if (!states.add(key(task.getName(), state.getName()))) {
                    throw new IllegalArgumentException("Task '" + task.getName() + "' has two states named '" + state.getName() + "'");
                }
            }
        }
        for (TaskDefinition task : definition.getTasks()) {
            for (StateDefinition state : task.getStates()) {
                String where = "State '" + state.getName() + "' of task '" + task.getName() + "'";
                condition(state.getConditionToBecomeActive(), where);
                int within = state.getAnswerWithin() == null ? 0 : state.getAnswerWithin();
                if (within < 0 || within > 0 && state.getInternalState() != com.Orka.ENUM.typeEnums.ORKA_INTERNAL_STATE.WAITING_FOR_INPUT) {
                    throw new IllegalArgumentException(where + " can only have a time to answer when it waits for a person, and not a negative one");
                }
                if (state.getInputDefinition() != null) {
                    schema(state.getInputDefinition().getJsonSchema(), where);
                    for (InputBinding binding : state.getInputDefinition().getBindings()) {
                        if (binding.getDestinationJsonPath() == null || !binding.getDestinationJsonPath().startsWith("$.")) {
                            throw new IllegalArgumentException(where + ": '" + binding.getDestinationJsonPath() + "' is not a path to an input field; it must start with $.");
                        }
                        reference(binding.getSource(), where);
                    }
                }
                if (state.getOutputDefinition() != null) {
                    schema(state.getOutputDefinition().getJsonSchema(), where);
                }
                if (state.getScriptDefinition() != null) {
                    named(state.getScriptDefinition().getDockerImage(), "The container image of " + where);
                    if (state.getScriptDefinition().getEnvironmentVariables().contains(null)) {
                        throw new IllegalArgumentException(where + " uses an environment variable that is no variable of the workflow");
                    }
                    for (String secret : state.getScriptDefinition().secretNames()) {
                        if (!Secret.NAME.matcher(secret).matches()) {
                            throw new IllegalArgumentException(where + ": '" + secret + "' is not the name of a secret");
                        }
                        if (state.getScriptDefinition().getEnvironmentVariables().stream().anyMatch(variable -> variable.getName().equals(secret))) {
                            throw new IllegalArgumentException(where + " uses both a secret and a variable named '" + secret + "'");
                        }
                    }
                }
            }
        }
        condition(definition.getCompletedCondition(), "The completed condition");
        condition(definition.getFailedCondition(), "The failed condition");
        condition(definition.getRunningCondition(), "The running condition");
    }

    private void condition(Condition condition, String where) {
        if (condition == null) {
            return;
        }
        for (AtomicCondition atomic : condition.getAtomicConditions()) {
            switch (atomic) {
                case null -> throw new IllegalArgumentException(where + " has a condition of an unknown kind");
                case StateInCondition in -> state(in.getTaskDefinitionName(), in.getStateDefinitionName(), where);
                case StateFailedCondition failed -> state(failed.getTaskDefinitionName(), failed.getStateDefinitionName(), where);
                case StateInputCondition input -> reference(input.getReference(), where);
                case StateOutputCondition output -> reference(output.getReference(), where);
                case WorkflowVariableCondition variable -> variable(variable.getVariableName(), where);
                default -> { }
            }
        }
        String problem = ConditionEngine.problem(condition);
        if (problem != null) {
            throw new IllegalArgumentException(where + ": " + problem);
        }
    }

    private void reference(DataReference reference, String where) {
        switch (reference) {
            case null -> throw new IllegalArgumentException(where + " takes a value from nowhere");
            case StateInputReference input -> {
                state(input.getTaskDefinitionName(), input.getStateDefinitionName(), where);
                path(input.getJsonPath(), where);
            }
            case StateOutputReference output -> {
                state(output.getTaskDefinitionName(), output.getStateDefinitionName(), where);
                path(output.getJsonPath(), where);
            }
            case WorkflowVariableReference variable -> variable(variable.getVariableName(), where);
            default -> { }
        }
    }

    private void state(String task, String state, String where) {
        if (!states.contains(key(task, state))) {
            throw new IllegalArgumentException(where + " refers to an unknown state: " + task + "::" + state);
        }
    }

    private void variable(String name, String where) {
        if (!variables.contains(name)) {
            throw new IllegalArgumentException(where + " refers to an unknown variable: " + name);
        }
    }

    private static void path(String path, String where) {
        if (path == null || !path.startsWith("$.")) {
            throw new IllegalArgumentException(where + ": '" + path + "' is not a path to a value; it must start with $.");
        }
    }

    private static void schema(String schema, String where) {
        if (schema == null || schema.isBlank()) {
            return;
        }
        try {
            JSON.readTree(schema);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(where + " has a schema that is not valid JSON: " + e.getOriginalMessage());
        }
    }

    private static void named(String name, String what) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(what + " needs a name");
        }
    }

    private static String key(String task, String state) {
        return task + "\u0000" + state;
    }
}
