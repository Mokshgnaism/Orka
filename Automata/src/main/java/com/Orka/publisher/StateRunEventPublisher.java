package com.Orka.publisher;

import com.Orka.util.AfterCommit;
import com.Orka.apiContract.generated.StateRunStartedEvent;
import com.Orka.entities.runtime.StateRun;
import com.Orka.events.KafkaTopics;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class StateRunEventPublisher {
    private final KafkaTemplate<String, byte[]> kafkaTemplate;

    public StateRunEventPublisher(KafkaTemplate<String, byte[]> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }
    /** Published after commit: ScriptExecutor and NotificationManager read the state run right away. */
    public void publishStateRunStartedEvent(StateRun stateRun) {
        String stateRunId = stateRun.getId().toString();
        AfterCommit.run(() -> send(stateRunId));
    }

    /** Tells NotificationManager that the run is over. */
    public void publishWorkflowFinished(java.util.UUID workflowRunId) {
        AfterCommit.run(() -> {
            try {
                byte[] event = com.Orka.apiContract.generated.WorkflowRunFinishedEvent.newBuilder()
                        .setWorkflowRunId(workflowRunId.toString()).build().toByteArray();
                kafkaTemplate.send(KafkaTopics.WORKFLOW_FINISHED, workflowRunId.toString(), event).get();
            } catch (Exception e) {
                log.error("[kafka unable to publish workflow finished event] {}", workflowRunId, e);
            }
        });
    }

    private void send(String stateRunId) {
        try{
            StateRunStartedEvent stateRunStartedEvent = StateRunStartedEvent.newBuilder().setId(stateRunId).build();
            kafkaTemplate.send(KafkaTopics.STATE_ACTIVATED, stateRunId, stateRunStartedEvent.toByteArray()).get();
            log.info("state activated event published for {}", stateRunId);
        }catch (Exception e){
            log.error("[kafka unable to publish state activated event] {}", stateRunId, e);
        }
    }
}
