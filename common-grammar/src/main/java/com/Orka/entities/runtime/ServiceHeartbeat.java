package com.Orka.entities.runtime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** When a service last said that it is running. */
@Entity
@Table(name = "service_heartbeat")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ServiceHeartbeat {
    @Id
    private String service;
    @Column(name = "last_seen", nullable = false)
    private Instant at;
}
