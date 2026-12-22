package com.Orka.service.publisher;

import com.Orka.events.KafkaTopics;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.ExecutionException;

@Slf4j
@Service
public class TaskRunEventPublisher {
    private final KafkaTemplate<String,byte[]>kafkaTemplate;

    public TaskRunEventPublisher(KafkaTemplate<String, byte[]> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public void publish_input_provided_event(UUID taskRunId, byte [] event){
        send(KafkaTopics.TASK_INPUT_PROVIDED, taskRunId, event);
    }

    /** The task is in this state (again): its script is to be run, or its person asked. */
    public void publishStateActivated(UUID stateRunId){
        send(KafkaTopics.STATE_ACTIVATED, stateRunId, com.Orka.apiContract.generated.StateRunStartedEvent.newBuilder().setId(stateRunId.toString()).build().toByteArray());
    }

    public void publishWorkflowFinished(UUID workflowRunId){
        send(KafkaTopics.WORKFLOW_FINISHED, workflowRunId, com.Orka.apiContract.generated.WorkflowRunFinishedEvent.newBuilder().setWorkflowRunId(workflowRunId.toString()).build().toByteArray());
    }

    /** Waits for Kafka. The change itself is stored already, and the other services find it later when this fails. */
    private void send(String topic, UUID key, byte[] event){
        try {
            kafkaTemplate.send(topic, key.toString(), event).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.error("Could not publish to {} for {}", topic, key, e);
        }
    }
}
