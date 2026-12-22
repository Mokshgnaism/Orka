package com.Orka.repository;

import com.Orka.entities.runtime.ServiceHeartbeat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

public interface ServiceHeartbeatRepository extends JpaRepository<ServiceHeartbeat, String> {
    /** One statement, because several instances of a service may do it at the same moment. */
    @Transactional
    @Modifying
    @Query(value = "INSERT INTO service_heartbeat (service, last_seen) VALUES (:service, :now) ON CONFLICT (service) DO UPDATE SET last_seen = excluded.last_seen", nativeQuery = true)
    void beat(@Param("service") String service, @Param("now") Instant now);
}
