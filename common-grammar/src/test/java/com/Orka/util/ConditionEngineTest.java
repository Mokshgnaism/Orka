package com.Orka.util;

import com.Orka.ENUM.typeEnums.ComparisonOperator;
import com.Orka.entities.condition.Condition;
import com.Orka.entities.condition.EvaluationContext;
import com.Orka.entities.condition.atomic.StateInCondition;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.runtime.TaskRun;
import com.Orka.entities.runtime.WorkflowRun;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConditionEngineTest {

    /** Conditions A, B and C are true when their task is in state S. */
    private static boolean evaluate(String expression, String trueNames) {
        WorkflowRun run = new WorkflowRun();
        run.setTaskRuns(Stream.of("A", "B", "C").map(name -> TaskRun.builder().taskDefinitionName(name)
                .currentStateDefinitionName(trueNames.contains(name) ? "S" : "other").build()).toList());
        Condition condition = Condition.builder().expression(expression).atomicConditions(List.of(in("A"), in("B"), in("C"))).build();
        return condition.isSatisified(new EvaluationContext(run, new WorkflowDefinition()));
    }

    private static StateInCondition in(String name) {
        return StateInCondition.builder().name(name).taskDefinitionName(name).stateDefinitionName("S").build();
    }

    @Test
    void spacesAroundOperatorsAndBracketsAreOptional() {
        for (String expression : List.of("(A && B) || C", "(A&&B)||C", " ( A && B ) || C ")) {
            assertThat(evaluate(expression, "AB")).as(expression).isTrue();
            assertThat(evaluate(expression, "C")).as(expression).isTrue();
            assertThat(evaluate(expression, "A")).as(expression).isFalse();
        }
    }

    @Test
    void notCanBeRepeatedAndApplyToAGroup() {
        assertThat(evaluate("! ! A", "A")).isTrue();
        assertThat(evaluate("!!A", "")).isFalse();
        assertThat(evaluate("A && !(B || C)", "A")).isTrue();
        assertThat(evaluate("A && !(B || C)", "AC")).isFalse();
    }

    @Test
    void anUnknownNameIsNamedInTheError() {
        assertThatThrownBy(() -> evaluate("A && D", "A")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("D");
    }

    @Test
    void notEqualComparesNumbersByValue() {
        var json = JsonNodeFactory.instance;
        assertThat(JsonUtility.compare(json.numberNode(5), json.numberNode(5.0), ComparisonOperator.NOT_EQUAL)).isFalse();
        assertThat(JsonUtility.compare(json.numberNode(5), json.numberNode(6.0), ComparisonOperator.NOT_EQUAL)).isTrue();
        assertThat(JsonUtility.compare(json.textNode("a"), json.textNode("b"), ComparisonOperator.NOT_EQUAL)).isTrue();
    }
}
