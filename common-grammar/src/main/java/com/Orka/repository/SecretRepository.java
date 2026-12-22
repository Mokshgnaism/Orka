package com.Orka.repository;

import com.Orka.entities.definition.Secret;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SecretRepository extends JpaRepository<Secret, UUID> {
    List<Secret> findByOwnerOrderByName(String owner);

    Optional<Secret> findByOwnerAndName(String owner, String name);
}
