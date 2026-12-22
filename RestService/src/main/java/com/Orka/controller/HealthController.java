package com.Orka.controller;

import com.Orka.entities.runtime.ServiceHeartbeat;
import com.Orka.repository.ServiceHeartbeatRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Which services are running. */
@RestController
public class HealthController {
    /** Three missed heartbeats. */
    static final Duration SILENT_AFTER = Duration.ofSeconds(35);
    private static final List<String> SERVICES = List.of("DefinitionManager", "RunManager", "Automata", "ScriptExecutor", "NotificationManager");
    private final ServiceHeartbeatRepository heartbeats;

    public HealthController(ServiceHeartbeatRepository heartbeats) {
        this.heartbeats = heartbeats;
    }

    public record Service(String name, boolean running, String lastSeen) {
    }

    @GetMapping("/api/health")
    public Map<String, List<Service>> health() {
        Map<String, ServiceHeartbeat> seen = heartbeats.findAll().stream().collect(Collectors.toMap(ServiceHeartbeat::getService, Function.identity()));
        Instant since = Instant.now().minus(SILENT_AFTER);
        // Only there when it is used.
        List<String> expected = seen.containsKey("AuthorizationManager") && seen.get("AuthorizationManager").getAt().isAfter(Instant.now().minus(Duration.ofHours(1)))
                ? java.util.stream.Stream.concat(SERVICES.stream(), java.util.stream.Stream.of("AuthorizationManager")).toList() : SERVICES;
        return Map.of("services", expected.stream().map(name -> {
            ServiceHeartbeat heartbeat = seen.get(name);
            return new Service(name, heartbeat != null && heartbeat.getAt().isAfter(since), heartbeat == null ? "" : heartbeat.getAt().toString());
        }).toList());
    }
}
