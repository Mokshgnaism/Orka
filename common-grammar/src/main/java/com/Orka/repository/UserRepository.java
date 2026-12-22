package com.Orka.repository;

import com.Orka.user.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByEmail(String email);

    Optional<User> findByUsername(String username);

    Optional<User> findFirstByEmailIgnoreCase(String email);

    boolean existsByUsernameIgnoreCase(String username);

    @org.springframework.data.jpa.repository.Query("SELECT u.username FROM User u WHERE LOCATE(:start, LOWER(u.username)) = 1 ORDER BY u.username")
    java.util.List<String> findUsernames(@org.springframework.data.repository.query.Param("start") String start, org.springframework.data.domain.Limit limit);

    @org.springframework.data.jpa.repository.Query("SELECT u.username FROM User u WHERE u.username IN :names")
    java.util.List<String> findExisting(@org.springframework.data.repository.query.Param("names") java.util.Collection<String> names);
}
