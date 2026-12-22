package com.Orka.repository;

import com.Orka.signin.ApiToken;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiTokenRepository extends JpaRepository<ApiToken, UUID> {
    Optional<ApiToken> findByHash(String hash);

    List<ApiToken> findByOwnerOrderByCreatedAtDesc(String owner);

    Optional<ApiToken> findByIdAndOwner(UUID id, String owner);
}
