package com.Orka.publisher;

import com.Orka.apiContract.generated.ScriptExecutionResult;
import com.Orka.events.KafkaTopics;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;

@lombok.extern.slf4j.Slf4j
@Service
public class KafkaPublisher {
    private final KafkaTemplate<String,byte[]> kafkaTemplate;

    public KafkaPublisher(KafkaTemplate<String, byte[]> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }
    /** Waits for Kafka. When this fails Automata finds the stored result by itself, a little later. */
    public void publish_scriptExecution(ScriptExecutionResult event){
        try {
            kafkaTemplate.send(KafkaTopics.SCRIPT_COMPLETED, event.getStateRunId(), event.toByteArray()).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.error("The result of the script of state run {} could not be announced", event.getStateRunId(), e);
        }
    }

}
