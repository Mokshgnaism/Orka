package com.Orka.controller;

import com.Orka.entities.runtime.ServiceHeartbeat;
import com.Orka.repository.ServiceHeartbeatRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HealthControllerTest {
    @Test
    void aServiceThatIsSilentOrWasNeverSeenIsNotRunning() {
        ServiceHeartbeatRepository heartbeats = mock(ServiceHeartbeatRepository.class);
        when(heartbeats.findAll()).thenReturn(List.of(new ServiceHeartbeat("Automata", Instant.now().minusSeconds(8)), new ServiceHeartbeat("RunManager", Instant.now().minusSeconds(60))));
        assertThat(new HealthController(heartbeats, "").health().get("services")).filteredOn(HealthController.Service::running)
                .extracting(HealthController.Service::name).containsExactly("Automata");
        assertThat(new HealthController(heartbeats, "").health().get("services")).extracting(HealthController.Service::name).doesNotContain("AuthorizationManager");
        assertThat(new HealthController(heartbeats, "localhost:6060").health().get("services")).extracting(HealthController.Service::name).contains("AuthorizationManager");
    }
}
