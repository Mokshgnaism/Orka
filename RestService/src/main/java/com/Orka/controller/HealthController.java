package com.Orka.controller;

import com.Orka.entities.runtime.ServiceHeartbeat;
import com.Orka.repository.ServiceHeartbeatRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Which services are running. */
@RestController
public class HealthController {
    /** Three missed heartbeats. */
    static final Duration SILENT_AFTER = Duration.ofSeconds(35);
    private static final List<String> SERVICES = List.of("DefinitionManager", "RunManager", "Automata", "ScriptExecutor", "NotificationManager");
    private final ServiceHeartbeatRepository heartbeats;

    private final List<String> expected;

    public HealthController(ServiceHeartbeatRepository heartbeats, @Value("${ORKA_AUTHORIZATION_MANAGER:}") String authorizationManager) {
        this.heartbeats = heartbeats;
        // That one only runs where it is asked for.
        this.expected = authorizationManager.isBlank() ? SERVICES : Stream.concat(SERVICES.stream(), Stream.of("AuthorizationManager")).toList();
    }

    public record Service(String name, boolean running, String lastSeen) {
    }

    @GetMapping("/api/health")
    public Map<String, List<Service>> health() {
        Map<String, ServiceHeartbeat> seen = heartbeats.findAll().stream().collect(Collectors.toMap(ServiceHeartbeat::getService, Function.identity()));
        Instant since = Instant.now().minus(SILENT_AFTER);
        return Map.of("services", expected.stream().map(name -> {
            ServiceHeartbeat heartbeat = seen.get(name);
            return new Service(name, heartbeat != null && heartbeat.getAt().isAfter(since), heartbeat == null ? "" : heartbeat.getAt().toString());
        }).toList());
    }
}
