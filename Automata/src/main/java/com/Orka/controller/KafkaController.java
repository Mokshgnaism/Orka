package com.Orka.controller;

import com.Orka.apiContract.generated.TaskRunInputProvidedEvent;
import com.Orka.apiContract.generated.ScriptExecutionResult;
import com.Orka.apiContract.generated.WorkflowRunCreatedEvent;
import com.Orka.repository.StateRunRepository;
import com.Orka.repository.TaskRunRepository;
import com.Orka.service.WorkflowRunEngine;
import com.google.protobuf.InvalidProtocolBufferException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import com.Orka.events.KafkaTopics;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Slf4j
@Transactional
public class KafkaController {
    private final StateRunRepository stateRunRepository;
    private final WorkflowRunEngine workflowRunEngine;
    private final TaskRunRepository taskRunRepository;

    public KafkaController(StateRunRepository stateRunRepository, WorkflowRunEngine workflowRunEngine, TaskRunRepository taskRunRepository) {
        this.stateRunRepository = stateRunRepository;
        this.workflowRunEngine = workflowRunEngine;
        this.taskRunRepository = taskRunRepository;
    }

    @KafkaListener(topics = KafkaTopics.WORKFLOW_CREATED, groupId = KafkaTopics.WORKFLOW_CREATED + "- automata service -group")
    public void listen_workflow_created(byte[] event) throws InvalidProtocolBufferException {
        workflowRunEngine.advanceWorkflow(UUID.fromString(WorkflowRunCreatedEvent.parseFrom(event).getWorkflowRunId()), true);
    }

    @KafkaListener(topics = KafkaTopics.SCRIPT_COMPLETED, groupId = KafkaTopics.SCRIPT_COMPLETED + "-automata service -group")
    public void listen_script_completed(byte[] event) throws InvalidProtocolBufferException {
        ScriptExecutionResult result = ScriptExecutionResult.parseFrom(event);
        UUID stateRunId = UUID.fromString(result.getStateRunId());
        // Only the id: the entities must be read after the run is locked, or they may be stale.
        UUID workflowRunId = stateRunRepository.findWorkflowRunId(stateRunId)
                .orElseThrow(() -> new IllegalStateException("state run not found: " + stateRunId));
        workflowRunEngine.scriptCompleted(workflowRunId, stateRunId, result.getError().isBlank() ? null : result.getError());
    }

    @KafkaListener(topics = KafkaTopics.TASK_INPUT_PROVIDED, groupId = KafkaTopics.TASK_INPUT_PROVIDED + "-automata -group")
    public void listen_input_provided(byte[] event) throws InvalidProtocolBufferException {
        UUID taskRunId = UUID.fromString(TaskRunInputProvidedEvent.parseFrom(event).getTaskRunID());
        log.info("Received input provided event for {}", taskRunId);
        taskRunRepository.findWorkflowRunId(taskRunId)
                .ifPresent(workflowRunId -> workflowRunEngine.advanceWorkflow(workflowRunId,false));
    }

}
