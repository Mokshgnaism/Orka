package com.Orka.controller;

import com.Orka.apiContract.generated.StateRunStartedEvent;
import com.Orka.events.KafkaTopics;
import com.Orka.service.ScriptRunner;
import lombok.extern.slf4j.Slf4j;
import org.postgresql.shaded.com.ongres.scram.client.ScramClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class KafkaController {
    private final ScriptRunner scriptRunner;

    public KafkaController(ScriptRunner scriptRunner) {
        this.scriptRunner = scriptRunner;
    }

    @KafkaListener(topics = KafkaTopics.STATE_ACTIVATED, groupId = KafkaTopics.STATE_ACTIVATED + "-ScriptExecutor -group")
    public void listenForStartingScripts(byte[] event) throws com.google.protobuf.InvalidProtocolBufferException {
        scriptRunner.detectAndStartScript(StateRunStartedEvent.parseFrom(event));
    }
}
