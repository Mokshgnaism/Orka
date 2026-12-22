package com.Orka.assembler;

import com.Orka.ENUM.typeEnums.VariableType;
import com.Orka.apiContract.generated.*;
import com.Orka.authorization.AuthorizationDtoMapper;
import com.Orka.authorization.AuthRoleMapper;
import com.Orka.entities.condition.atomic.StateFailedCondition;
import com.Orka.entities.condition.atomic.StateInCondition;
import com.Orka.entities.condition.atomic.StateInputCondition;
import com.Orka.entities.condition.atomic.StateOutputCondition;
import com.Orka.entities.condition.atomic.WorkflowVariableCondition;
import com.Orka.entities.datareference.ConstantReference;
import com.Orka.entities.datareference.StateInputReference;
import com.Orka.entities.datareference.StateOutputReference;
import com.Orka.entities.datareference.WorkflowVariableReference;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.util.JsonUtility;
import com.Orka.util.ProtoEnumMapper;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * The reverse of {@link WorkflowDefinitionAssembler}: writes a stored definition as the request that creates it.
 * For definitions from before the request itself was kept, so that they can be drawn and opened too.
 */
public final class WorkflowDefinitionExporter {
    private WorkflowDefinitionExporter() {
    }

    public static CreateWorkflowDefinitionRequest export(WorkflowDefinition definition) {
        CreateWorkflowDefinitionRequest.Builder request = CreateWorkflowDefinitionRequest.newBuilder()
                .setName(text(definition.getName()))
                .setDescription(text(definition.getDescription()))
                .setVersion(number(definition.getVersion()))
                .addAllAuthorizations(AuthorizationDtoMapper.workflowDefinitionGrants(definition));
        if (definition.getStartState() != null) {
            request.setStartStateDefinitionName(text(definition.getStartState().getName()));
        }
        each(definition.getVariableDefinitions()).forEach(variable -> request.addWorkflowVariables(variable(variable)));
        each(definition.getTasks()).forEach(task -> {
            if (task.getId().equals(definition.getStartTaskDefinitionId())) {
                request.setStartTaskDefinitionName(text(task.getName()));
            }
            TaskDefinition.Builder builder = TaskDefinition.newBuilder().setName(text(task.getName())).setDescription(text(task.getDescription()));
            each(task.getAuthorizations()).forEach(grant -> builder.addAuthorizations(TaskDefinitionAuthorization.newBuilder()
                    .setUsername(text(grant.getUsername())).setAuthorization(AuthRoleMapper.toProto(grant.getAuthRole()))));
            each(task.getStates()).forEach(state -> builder.addStates(state(state)));
            request.addTaskDefinitions(builder);
        });
        if (definition.getCompletedCondition() != null) request.setCompletedCondition(condition(definition.getCompletedCondition()));
        if (definition.getFailedCondition() != null) request.setFailedCondition(condition(definition.getFailedCondition()));
        if (definition.getRunningCondition() != null) request.setRunningCondition(condition(definition.getRunningCondition()));
        return request.build();
    }

    private static StateDefinition state(com.Orka.entities.definition.StateDefinition state) {
        StateDefinition.Builder builder = StateDefinition.newBuilder().setName(text(state.getName())).setPriority(number(state.getPriority()))
                .setAnswerWithin(number(state.getAnswerWithin()));
        if (state.getInternalState() != null) {
            builder.setInternalState(ProtoEnumMapper.toProto(state.getInternalState(), OrkaInternalState.class));
        }
        if (state.getConditionToBecomeActive() != null) {
            builder.setCondition(condition(state.getConditionToBecomeActive()));
        }
        if (state.getInputDefinition() != null) {
            InputDefinition.Builder input = InputDefinition.newBuilder().setJsonSchema(text(state.getInputDefinition().getJsonSchema()));
            each(state.getInputDefinition().getBindings()).forEach(binding -> input.addInputBindings(InputBinding.newBuilder()
                    .setDestinationPath(text(binding.getDestinationJsonPath())).setDataReference(reference(binding.getSource()))));
            builder.setInputDefinition(input);
        }
        if (state.getOutputDefinition() != null) {
            builder.setOutputDefinition(OutputDefinition.newBuilder().setJsonSchema(text(state.getOutputDefinition().getJsonSchema())));
        }
        var script = state.getScriptDefinition();
        if (script != null) {
            ScriptDefinition.Builder out = ScriptDefinition.newBuilder().setScriptName(text(script.getScriptName())).setDockerImage(text(script.getDockerImage()))
                    .setVersion(number(script.getVersion())).setEntryCommand(text(script.getEntryCommand()))
                    .setTimeout(number(script.getTimeout())).setMaxRetries(number(script.getMaxRetries())).addAllSecrets(script.secretNames());
            each(script.getEnvironmentVariables()).stream().filter(Objects::nonNull).forEach(variable -> out.addEnvironmentVariables(variable(variable)));
            builder.setScriptDefinition(out);
        }
        return builder.build();
    }

    private static VariableDefinition variable(com.Orka.internal.VariableDefinition variable) {
        VariableDefinition.Builder builder = VariableDefinition.newBuilder().setName(text(variable.getName()));
        if (variable.getType() != null) {
            builder.setVariableType(ProtoEnumMapper.<com.Orka.apiContract.generated.VariableType>toProto((VariableType) variable.getType(), com.Orka.apiContract.generated.VariableType.class));
        }
        if (variable.getDefaultValue() != null) {
            builder.setDefaultValue(JsonUtility.translateToProtobufValue(variable.getDefaultValue()));
        }
        return builder.build();
    }

    private static Condition condition(com.Orka.entities.condition.Condition condition) {
        Condition.Builder builder = Condition.newBuilder().setConditionName(text(condition.getName())).setExpression(text(condition.getExpression()));
        each(condition.getAtomicConditions()).forEach(atomic -> {
            AtomicCondition.Builder out = AtomicCondition.newBuilder().setName(text(atomic.getName()));
            switch (atomic) {
                case StateInCondition in -> out.setStateIn(com.Orka.apiContract.generated.StateInCondition.newBuilder()
                        .setDestinationTaskDefinitionName(text(in.getTaskDefinitionName())).setRequiredStateDefinitionName(text(in.getStateDefinitionName())));
                case StateFailedCondition failed -> out.setStateFailed(com.Orka.apiContract.generated.StateFailedCondition.newBuilder()
                        .setDestinationTaskDefinitionName(text(failed.getTaskDefinitionName())).setRequiredStateDefinitionName(text(failed.getStateDefinitionName())));
                case StateInputCondition input -> out.setStateInput(com.Orka.apiContract.generated.StateInputCondition.newBuilder()
                        .setDestinationTaskDefinitionName(input.getReference() == null ? "" : text(input.getReference().getTaskDefinitionName()))
                        .setExpectedValue(JsonUtility.translateToProtobufValue(input.getExpectedValue()))
                        .setDataReference(reference(input.getReference())).setComparisonOperator(operator(input.getOperator())));
                case StateOutputCondition output -> out.setStateOutput(com.Orka.apiContract.generated.StateOutputCondition.newBuilder()
                        .setDestinationTaskDefinitionName(output.getReference() == null ? "" : text(output.getReference().getTaskDefinitionName()))
                        .setExpectedValue(JsonUtility.translateToProtobufValue(output.getExpectedValue()))
                        .setDataReference(reference(output.getReference())).setComparisonOperator(operator(output.getOperator())));
                case WorkflowVariableCondition variable -> out.setWorkflowVariable(com.Orka.apiContract.generated.WorkflowVariableCondition.newBuilder()
                        .setWorkflowVariableName(text(variable.getVariableName()))
                        .setExpectedValue(JsonUtility.translateToProtobufValue(variable.getExpectedValue())).setComparisonOperator(operator(variable.getOperator())));
                default -> { }
            }
            builder.addAtomicConditions(out);
        });
        return builder.build();
    }

    private static ComparisonOperator operator(com.Orka.ENUM.typeEnums.ComparisonOperator operator) {
        return operator == null ? ComparisonOperator.COMPARISON_OPERATOR_UNSPECIFIED : ProtoEnumMapper.toProto(operator, ComparisonOperator.class);
    }

    private static DataReference reference(com.Orka.entities.datareference.DataReference reference) {
        DataReference.Builder builder = DataReference.newBuilder();
        switch (reference) {
            case ConstantReference constant -> builder.setConstant(com.Orka.apiContract.generated.ConstantReference.newBuilder()
                    .setValue(JsonUtility.translateToProtobufValue(constant.getJsonValue())));
            case StateInputReference input -> builder.setStateInput(com.Orka.apiContract.generated.StateInputReference.newBuilder()
                    .setTaskDefinitionName(text(input.getTaskDefinitionName())).setStateDefinitionName(text(input.getStateDefinitionName())).setJsonPath(text(input.getJsonPath())));
            case StateOutputReference output -> builder.setStateOutput(com.Orka.apiContract.generated.StateOutputReference.newBuilder()
                    .setTaskDefinitionName(text(output.getTaskDefinitionName())).setStateDefinitionName(text(output.getStateDefinitionName())).setJsonPath(text(output.getJsonPath())));
            case WorkflowVariableReference variable -> builder.setWorkflowVariable(com.Orka.apiContract.generated.WorkflowVariableReference.newBuilder()
                    .setVariableName(text(variable.getVariableName())));
            case null, default -> { }
        }
        return builder.build();
    }

    private static String text(String text) {
        return text == null ? "" : text;
    }

    private static int number(Integer number) {
        return number == null ? 0 : number;
    }

    private static <T> Collection<T> each(Collection<T> items) {
        return items == null ? List.of() : items;
    }
}
