package com.Orka.signin;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Lets a program act as its owner. Only a hash is kept, so nobody can read the token here. */
@Entity
@Table(name = "api_token", uniqueConstraints = @UniqueConstraint(name = "api_token_hash", columnNames = "hash"),
        indexes = @Index(name = "api_token_owner", columnList = "owner"))
@Getter
@Setter
@NoArgsConstructor
public class ApiToken {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private String owner;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private String hash;
    @Column(nullable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant expiresAt;
    private Instant lastUsedAt;
}
