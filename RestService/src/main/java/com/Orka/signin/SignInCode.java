package com.Orka.signin;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/** One emailed sign-in code. Only a hash of the code is kept. */
@Entity
@Table(name = "sign_in_code", indexes = @Index(name = "sign_in_code_email", columnList = "email, createdAt"))
@Getter
@Setter
@NoArgsConstructor
public class SignInCode {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private String email;
    @Column(nullable = false)
    private String codeHash;
    /** Address of whoever asked, for the limit per network address. */
    private String requestedFrom;
    @Column(nullable = false)
    private Instant createdAt;
    private int wrongTries;
    private Instant usedAt;
}
