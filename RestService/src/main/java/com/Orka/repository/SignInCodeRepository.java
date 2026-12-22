package com.Orka.repository;

import com.Orka.signin.SignInCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SignInCodeRepository extends JpaRepository<SignInCode, UUID> {
    /** Locked, so that guesses sent at the same moment are counted one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<SignInCode> findFirstByEmailOrderByCreatedAtDesc(String email);

    List<SignInCode> findByEmailAndCreatedAtAfterOrderByCreatedAtDesc(String email, Instant after);

    long countByRequestedFromAndCreatedAtAfter(String address, Instant after);

    void deleteByCreatedAtBefore(Instant before);
}
