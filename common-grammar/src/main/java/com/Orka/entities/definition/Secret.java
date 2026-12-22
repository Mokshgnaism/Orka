package com.Orka.entities.definition;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

/** A password or key for the scripts of its owner's workflows. The value is encrypted and never shown again. */
@Entity
@Table(name = "secret", uniqueConstraints = @UniqueConstraint(name = "secret_name", columnNames = {"owner", "name"}))
@Getter
@Setter
@NoArgsConstructor
public class Secret {
    /** It becomes an environment variable. */
    public static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,63}");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private String owner;
    @Column(nullable = false)
    private String name;
    @Column(columnDefinition = "text", nullable = false)
    private String sealed;
    @Column(nullable = false)
    private Instant updatedAt;
}
