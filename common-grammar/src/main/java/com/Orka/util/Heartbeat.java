package com.Orka.util;

import com.Orka.repository.ServiceHeartbeatRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Says every few seconds that this service is running. The dashboard shows when one has gone silent. */
@Component
@ConditionalOnProperty("spring.application.name")
public class Heartbeat {
    private final ServiceHeartbeatRepository heartbeats;
    private final String service;

    public Heartbeat(ServiceHeartbeatRepository heartbeats, @Value("${spring.application.name}") String service) {
        this.heartbeats = heartbeats;
        this.service = service;
    }

    @Scheduled(fixedDelay = 10_000)
    public void beat() {
        heartbeats.beat(service, Instant.now());
    }
}
