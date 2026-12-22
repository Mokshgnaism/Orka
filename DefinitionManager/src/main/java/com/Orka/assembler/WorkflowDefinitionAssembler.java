package com.Orka.assembler;

import com.Orka.authorization.AuthRoleMapper;

import com.Orka.apiContract.generated.*;
import com.Orka.assembler.StateAssemblerUtil.ConditionAssembler;
import com.Orka.assembler.utilResolver.WorkflowReferenceResolver;
import com.Orka.entities.authorization.WorkflowDefinitionAuthorization;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.ENUM.AuthEnums.WORKFLOW_DEFINITION_AUTH_ROLE;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import lombok.extern.slf4j.Slf4j;
@Slf4j
public class WorkflowDefinitionAssembler {
    public static WorkflowDefinition  assembleWorkflowDefinition(CreateWorkflowDefinitionRequest request) throws IllegalArgumentException {
        String workflowDefinitionName = request.getName();
        String workflowDefinitionDescription = request.getDescription();
        // The creator is the authenticated caller (set by RestService), never a client-supplied field.
        String creatorName = request.getUsername();
        if (creatorName == null || creatorName.isBlank()) {
            throw new IllegalArgumentException("Creator username is required");
        }
        Integer version = request.getVersion();

        String startTaskDefinitionName = request.getStartTaskDefinitionName();
        UUID workflowDefinitionId  = UUID.randomUUID();

        String startStateDefinitionName = request.getStartStateDefinitionName();

        List<com.Orka.apiContract.generated.WorkflowDefinitionAuthorization> workflowDefinitionAuthorizationDTOS = request.getAuthorizationsList();


//      this task definition is the generated proto one not the original one please don't mistake it for that .
        List<TaskDefinition> taskDefinitionsDTOS = request.getTaskDefinitionsList();

        log.info("Assemble Workflow Definition {} ", workflowDefinitionName );

//        log.debug("[DTO] TaskDTOS received at workflow assembler : {}",taskDefinitionsDTOS);
//        this is also generated proto not the original one .
        List<VariableDefinition> variableDefinitionDTOS = request.getWorkflowVariablesList();
//        log.debug("[DTO] VariableDTOS received at workflow assembler : {}",variableDefinitionDTOS);

        List<WorkflowDefinitionAuthorization> authorizations = new ArrayList<>();
        for(var authDTO :  workflowDefinitionAuthorizationDTOS){
            if (authDTO.getUsername().isBlank()) {
                throw new IllegalArgumentException("Grant username must not be blank");
            }
            authorizations.add(
                    WorkflowDefinitionAuthorization.builder()
                            .workflowDefinitionId(workflowDefinitionId)
                            .username(authDTO.getUsername())
                            .authRole(AuthRoleMapper.toEntity(authDTO.getAuthorization()))
                            .build()
            );
        }
//        log.debug("[authDTO] received auth DTOS :  {}",workflowDefinitionAuthorizationDTOS);

        log.debug("[CREATED] AUTH : {} ",authorizations);


        List<com.Orka.internal.VariableDefinition> createdVariableDefinitions = variableDefinitionDTOS.stream().map(variableDefinitionDTO -> VariableDefinitionAssembler.assemble(variableDefinitionDTO,workflowDefinitionId)).toList();
        List<com.Orka.entities.definition.TaskDefinition> createdTaskDefinitions = taskDefinitionsDTOS.stream().map(taskDefinition -> TaskDefinitionAssembler.assemble(taskDefinition,workflowDefinitionId,createdVariableDefinitions)).toList();


        List<UUID>startTaskDefinitionIds = createdTaskDefinitions.stream().filter(taskDefinition -> startTaskDefinitionName.equals(taskDefinition.getName())).map(com.Orka.entities.definition.TaskDefinition::getId).toList();

        List<com.Orka.entities.definition.StateDefinition> stateDefinitionsList =
                createdTaskDefinitions.stream()
                        .filter(taskDefinition -> startTaskDefinitionName.equals(taskDefinition.getName()))
                        .flatMap(taskDefinition -> taskDefinition.getStates().stream())
                        .filter(stateDefinition -> startStateDefinitionName.equals(stateDefinition.getName()))
                        .toList();


        if(startTaskDefinitionIds.isEmpty()){
            throw new IllegalArgumentException("The start task '" + startTaskDefinitionName + "' does not exist");
        }
        if(stateDefinitionsList.isEmpty()){
            throw new IllegalArgumentException("The start state '" + startStateDefinitionName + "' does not exist in task '" + startTaskDefinitionName + "'");
        }
        log.info("[CREATED] start State Name {}",stateDefinitionsList.getFirst().getName());

        Set<String>taskNames = createdTaskDefinitions.stream().map(com.Orka.entities.definition.TaskDefinition::getName).collect(Collectors.toSet());
        if(taskNames.size() != createdTaskDefinitions.size()){
            throw new IllegalArgumentException("Duplicated task Names");
        }

        Set<String>stateNames =  createdVariableDefinitions.stream().map(com.Orka.internal.VariableDefinition::getName).collect(Collectors.toSet());
        if(stateNames.size() != createdVariableDefinitions.size()){
            throw new IllegalArgumentException("Duplicated variable names");
        }

        createdTaskDefinitions.stream().map(td -> {log.debug("[CREATED] task : \n" +
                        "[Task Name] : {} \n" +
                        "[workflowDefinitionId] : {}] \n" +
                        "[description] : {}] \n"
                ,td.getName(),td.getWorkflowDefinitionId(),td.getDescription());
            return null;
        });

        createdVariableDefinitions.stream().map(variableDefinition ->
                {
                    log.debug("[variable name]:{}\n" +
                            "[workflowDefinitionId]:{}\n]" +
                            "[id]" +
                            "[type]:{}\n]" +
                            "[defaultValue]:{}\n]",
                            variableDefinition.getName(),variableDefinition.getId(),variableDefinition.getType(),variableDefinition.getDefaultValue());
                    return null;
                });

        Condition failedConditionDTO = request.getFailedCondition();
        Condition completedConditionDTO = request.getCompletedCondition();
        Condition runningConditionDTO = request.getRunningCondition();
        com.Orka.entities.condition.Condition failedCondition = null;
        if (failedConditionDTO != null) {
            failedCondition = ConditionAssembler.assemble(failedConditionDTO, workflowDefinitionId);
        }
        com.Orka.entities.condition.Condition completedCondition = null;
        if (completedConditionDTO != null) {
            completedCondition = ConditionAssembler.assemble(completedConditionDTO, workflowDefinitionId);
        }
        com.Orka.entities.condition.Condition runningCondition = null;
        if (runningConditionDTO != null) {
            runningCondition = ConditionAssembler.assemble(runningConditionDTO, workflowDefinitionId);
        }

        WorkflowDefinition workflowDefinition =  WorkflowDefinition.builder()
                .id(workflowDefinitionId)
                .name(workflowDefinitionName)
                .description(workflowDefinitionDescription)
                .version(version)
                .creatorName(creatorName)
                .startTaskDefinitionId(startTaskDefinitionIds.getFirst())
                .startState(stateDefinitionsList.getFirst())
                .authorizationList(authorizations)
                .tasks(createdTaskDefinitions)
                .variableDefinitions(createdVariableDefinitions)
//                .failedCondition(failedCondition)
//                .completedCondition(completedCondition)
//                .runningCondition(runningCondition)
                .build();
        workflowDefinition.setFailedCondition(failedCondition);
        workflowDefinition.setCompletedCondition(completedCondition);
        workflowDefinition.setRunningCondition(runningCondition);

        workflowDefinition.getTasks().forEach(task -> {task.setWorkflowDefinition(workflowDefinition);});

        workflowDefinition.getAuthorizationList().forEach(auth->{auth.setWorkflowDefinition(workflowDefinition);});

        workflowDefinition.getVariableDefinitions().forEach(variable -> {variable.setWorkflowDefinition(workflowDefinition);});

//        resolve the ids which were not filled by us in the dfs (state input reference and state output reference only contained ids until this point)
        WorkflowReferenceResolver.resolve(workflowDefinition);
        com.Orka.assembler.utilResolver.DefinitionValidator.validate(workflowDefinition);
        return workflowDefinition;
    }
}
