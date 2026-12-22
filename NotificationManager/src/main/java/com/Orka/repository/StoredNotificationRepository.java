package com.Orka.repository;

import com.Orka.notification.model.StoredNotification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StoredNotificationRepository extends JpaRepository<StoredNotification, UUID> {
    Optional<StoredNotification> findByUsernameAndAbout(String username, String about);

    List<StoredNotification> findByTaskRunId(UUID taskRunId);

    List<StoredNotification> findTop50ByUsernameOrderByCreatedAtDesc(String username);

    long countByUsernameAndReadAtIsNull(String username);

    List<StoredNotification> findByTaskRunIdAndReadAtIsNull(UUID taskRunId);

    @Query("select n.id from StoredNotification n where n.nextEmailAt <= :now order by n.nextEmailAt limit 50")
    List<UUID> dueEmails(Instant now);

    @Modifying
    @Query("update StoredNotification n set n.readAt = :now where n.username = :username and n.readAt is null")
    int readAll(String username, Instant now);

    @Modifying
    @Query("update StoredNotification n set n.readAt = :now where n.username = :username and n.id = :id and n.readAt is null")
    int read(String username, UUID id, Instant now);

    @Modifying
    @Query("delete from StoredNotification n where n.readAt < :readBefore or n.createdAt < :createdBefore")
    void deleteOld(Instant readBefore, Instant createdBefore);
}
