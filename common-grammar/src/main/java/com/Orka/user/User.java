package com.Orka.user;

import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Getter
@Setter
@ToString
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "users")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;

    @Column(unique = true,nullable = false)
    String username;

    String name;

    String email;

    /** Not used any more: people sign in with an emailed code. */
    @ToString.Exclude
    String password;

    boolean emailVerified;

    /** False when the person turned emails about tasks and runs off. Null (older accounts) means on. */
    Boolean taskEmails;

    public boolean wantsTaskEmails() {
        return !Boolean.FALSE.equals(taskEmails);
    }
}
