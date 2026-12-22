package com.Orka.assembler;

import com.Orka.ENUM.AuthEnums.WORKFLOW_DEFINITION_AUTH_ROLE;
import com.Orka.apiContract.generated.CreateWorkflowDefinitionRequest;
import com.Orka.apiContract.generated.WorkflowDefinitionAuthRole;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.testutil.TestFixtures;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorkflowDefinitionAssemblerTest {

    @Test
    void assembleWorkflowDefinition_success() {
        WorkflowDefinition result = WorkflowDefinitionAssembler.assembleWorkflowDefinition(
                TestFixtures.minimalWorkflowRequest());

        assertNotNull(result);
        assertEquals("Test Workflow", result.getName());
        assertEquals("Workflow for unit tests", result.getDescription());
        assertEquals(1, result.getVersion());
        assertEquals("testCreator", result.getCreatorName());
        assertEquals(1, result.getTasks().size());
        assertEquals(1, result.getVariableDefinitions().size());
        assertEquals("startState", result.getStartState().getName());
        assertEquals("task1", result.getTasks().getFirst().getName());
        assertEquals(1, result.getAuthorizationList().size());
        assertEquals(WORKFLOW_DEFINITION_AUTH_ROLE.VIEWER, result.getAuthorizationList().getFirst().getAuthRole());
        assertSame(result, result.getTasks().getFirst().getWorkflowDefinition());
        assertSame(result, result.getVariableDefinitions().getFirst().getWorkflowDefinition());
    }

    @Test
    void assembleWorkflowDefinition_mapsConfiguratorRole() {
        CreateWorkflowDefinitionRequest request = TestFixtures.minimalWorkflowRequest().toBuilder()
                .clearAuthorizations()
                .addAuthorizations(com.Orka.apiContract.generated.WorkflowDefinitionAuthorization.newBuilder()
                        .setUsername("configurator")
                        .setAuthorization(WorkflowDefinitionAuthRole.WORKFLOW_DEFINITION_CONFIGURATOR)
                        .build())
                .build();

        WorkflowDefinition result = WorkflowDefinitionAssembler.assembleWorkflowDefinition(request);

        assertEquals(WORKFLOW_DEFINITION_AUTH_ROLE.CONFIGURATOR, result.getAuthorizationList().getFirst().getAuthRole());
    }

    @Test
    void assembleWorkflowDefinition_rejectsUnspecifiedRole() {
        CreateWorkflowDefinitionRequest request = TestFixtures.minimalWorkflowRequest().toBuilder()
                .clearAuthorizations()
                .addAuthorizations(com.Orka.apiContract.generated.WorkflowDefinitionAuthorization.newBuilder()
                        .setUsername("someone")
                        .setAuthorization(WorkflowDefinitionAuthRole.WORKFLOW_UNSPECIFIED)
                        .build())
                .build();

        assertThrows(IllegalArgumentException.class, () -> WorkflowDefinitionAssembler.assembleWorkflowDefinition(request));
    }

    @Test
    void assembleWorkflowDefinition_rejectsBlankGrantUsername() {
        CreateWorkflowDefinitionRequest request = TestFixtures.minimalWorkflowRequest().toBuilder()
                .clearAuthorizations()
                .addAuthorizations(com.Orka.apiContract.generated.WorkflowDefinitionAuthorization.newBuilder()
                        .setUsername(" ")
                        .setAuthorization(WorkflowDefinitionAuthRole.WORKFLOW_DEFINITION_VIEWER)
                        .build())
                .build();

        assertThrows(IllegalArgumentException.class, () -> WorkflowDefinitionAssembler.assembleWorkflowDefinition(request));
    }

    @Test
    void assembleWorkflowDefinition_throwsWhenStartTaskMissing() {
        CreateWorkflowDefinitionRequest request = TestFixtures.minimalWorkflowRequest().toBuilder()
                .setStartTaskDefinitionName("missingTask")
                .build();

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> WorkflowDefinitionAssembler.assembleWorkflowDefinition(request));

        assertEquals("The start task 'missingTask' does not exist", ex.getMessage());
    }

    @Test
    void assembleWorkflowDefinition_throwsWhenStartStateMissing() {
        CreateWorkflowDefinitionRequest request = TestFixtures.minimalWorkflowRequest().toBuilder()
                .setStartStateDefinitionName("missingState")
                .build();

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> WorkflowDefinitionAssembler.assembleWorkflowDefinition(request));

        assertEquals("The start state 'missingState' does not exist in task 'task1'", ex.getMessage());
    }

    @Test
    void assembleWorkflowDefinition_throwsWhenDuplicateTaskNames() {
        CreateWorkflowDefinitionRequest request = TestFixtures.minimalWorkflowRequest().toBuilder()
                .addTaskDefinitions(TestFixtures.minimalTask("task1", "otherState"))
                .build();

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> WorkflowDefinitionAssembler.assembleWorkflowDefinition(request));

        assertEquals("Duplicated task Names", ex.getMessage());
    }

    @Test
    void assembleWorkflowDefinition_throwsWhenDuplicateVariableNames() {
        CreateWorkflowDefinitionRequest request = TestFixtures.minimalWorkflowRequest().toBuilder()
                .addWorkflowVariables(com.Orka.apiContract.generated.VariableDefinition.newBuilder()
                        .setName("myVar")
                        .setVariableType(com.Orka.apiContract.generated.VariableType.INTEGER)
                        .build())
                .build();

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> WorkflowDefinitionAssembler.assembleWorkflowDefinition(request));

        assertEquals("Duplicated variable names", ex.getMessage());
    }

    @Test
    void assembleWorkflowDefinition_withOptionalConditions() {
        CreateWorkflowDefinitionRequest request = TestFixtures.minimalWorkflowRequest().toBuilder()
                .setFailedCondition(com.Orka.apiContract.generated.Condition.newBuilder()
                        .setConditionName("failed")
                        .setExpression("F")
                        .build())
                .setCompletedCondition(com.Orka.apiContract.generated.Condition.newBuilder()
                        .setConditionName("completed")
                        .setExpression("C")
                        .build())
                .setRunningCondition(com.Orka.apiContract.generated.Condition.newBuilder()
                        .setConditionName("running")
                        .setExpression("R")
                        .build())
                .build();

        WorkflowDefinition result = WorkflowDefinitionAssembler.assembleWorkflowDefinition(request);

        assertNotNull(result.getFailedCondition());
        assertNotNull(result.getCompletedCondition());
        assertNotNull(result.getRunningCondition());
        assertEquals("failed", result.getFailedCondition().getName());
        assertEquals("completed", result.getCompletedCondition().getName());
        assertEquals("running", result.getRunningCondition().getName());
    }

    private static CreateWorkflowDefinitionRequest failsWhen(String task, String state) {
        return TestFixtures.minimalWorkflowRequest().toBuilder().setFailedCondition(com.Orka.apiContract.generated.Condition.newBuilder().setExpression("f").addAtomicConditions(
                com.Orka.apiContract.generated.AtomicCondition.newBuilder().setName("f").setStateFailed(
                        com.Orka.apiContract.generated.StateFailedCondition.newBuilder()
                                .setDestinationTaskDefinitionName(task).setRequiredStateDefinitionName(state)))).build();
    }

    @Test
    void assembleWorkflowDefinition_acceptsAStateFailedCondition() {
        var condition = WorkflowDefinitionAssembler.assembleWorkflowDefinition(failsWhen("task1", "startState")).getFailedCondition();
        var atomic = assertInstanceOf(com.Orka.entities.condition.atomic.StateFailedCondition.class, condition.getAtomicConditions().getFirst());
        assertEquals("task1", atomic.getTaskDefinitionName());
        assertEquals("startState", atomic.getStateDefinitionName());
    }

    @Test
    void assembleWorkflowDefinition_rejectsAStateFailedConditionOnAnUnknownState() {
        assertThrows(IllegalArgumentException.class,
                () -> WorkflowDefinitionAssembler.assembleWorkflowDefinition(failsWhen("task1", "typo")));
    }

    /** Two tasks may both have a state with the same name. */
    @Test
    void assembleWorkflowDefinition_takesTheStartStateFromTheStartTask() {
        CreateWorkflowDefinitionRequest base = TestFixtures.minimalWorkflowRequest();
        CreateWorkflowDefinitionRequest request = base.toBuilder().clearTaskDefinitions()
                .addTaskDefinitions(base.getTaskDefinitions(0).toBuilder().setName("other"))
                .addTaskDefinitions(base.getTaskDefinitions(0))
                .build();

        WorkflowDefinition result = WorkflowDefinitionAssembler.assembleWorkflowDefinition(request);

        assertSame(result.getTasks().get(1).getStates().getFirst(), result.getStartState());
    }

    // ---- what would only fail in the middle of a run ----

    private static CreateWorkflowDefinitionRequest completedWhen(String expression, com.Orka.apiContract.generated.AtomicCondition... conditions) {
        return TestFixtures.minimalWorkflowRequest().toBuilder().setCompletedCondition(com.Orka.apiContract.generated.Condition.newBuilder()
                .setExpression(expression).addAllAtomicConditions(java.util.List.of(conditions))).build();
    }

    private static com.Orka.apiContract.generated.AtomicCondition in(String name, String task, String state) {
        return com.Orka.apiContract.generated.AtomicCondition.newBuilder().setName(name).setStateIn(com.Orka.apiContract.generated.StateInCondition.newBuilder()
                .setDestinationTaskDefinitionName(task).setRequiredStateDefinitionName(state)).build();
    }

    private static String refusal(CreateWorkflowDefinitionRequest request) {
        return assertThrows(IllegalArgumentException.class, () -> WorkflowDefinitionAssembler.assembleWorkflowDefinition(request)).getMessage();
    }

    @Test
    void aConditionOnAStateThatDoesNotExistIsRefused() {
        assertTrue(refusal(completedWhen("c", in("c", "task1", "nowhere"))).contains("task1::nowhere"));
    }

    @Test
    void anExpressionThatCannotBeEvaluatedIsRefused() {
        var c = in("c", "task1", "startState");
        assertDoesNotThrow(() -> WorkflowDefinitionAssembler.assembleWorkflowDefinition(completedWhen("!(c && c) || c", c)));
        for (String bad : new String[]{"c &&", "(c", "c)", "c c", "d", "", "&&"}) {
            assertNotNull(refusal(completedWhen(bad, c)), bad);
        }
    }

    @Test
    void theDescriptionOfATaskIsKept() {
        var request = TestFixtures.minimalWorkflowRequest().toBuilder();
        request.getTaskDefinitionsBuilder(0).setDescription("what to do");
        assertEquals("what to do", WorkflowDefinitionAssembler.assembleWorkflowDefinition(request.build()).getTasks().getFirst().getDescription());
    }

    @Test
    void aConditionOfNoKindIsRefused() {
        assertTrue(refusal(completedWhen("c", com.Orka.apiContract.generated.AtomicCondition.newBuilder().setName("c").build())).contains("nothing to check"));
    }
}
