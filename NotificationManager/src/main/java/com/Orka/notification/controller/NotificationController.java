package com.Orka.notification.controller;

import com.Orka.notification.model.StoredNotification;
import com.Orka.repository.StoredNotificationRepository;
import com.Orka.util.JwtUtil;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The signed-in person's own notifications. This service has no Spring Security, so it reads the cookie itself. */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
    private final StoredNotificationRepository notifications;
    private final JwtUtil jwtUtil;

    public NotificationController(StoredNotificationRepository notifications, JwtUtil jwtUtil) {
        this.notifications = notifications;
        this.jwtUtil = jwtUtil;
    }

    public record Item(UUID id, String kind, String title, String message, String link, String createdAt, boolean read) {
    }

    public record Inbox(long unread, List<Item> notifications) {
    }

    @GetMapping
    @Transactional(readOnly = true)
    public Inbox list(@CookieValue(name = "JWT_COOKIE", required = false) String token) {
        return inbox(username(token));
    }

    /** Marks one as read, or all of them when no id is given. */
    @PostMapping("/read")
    @Transactional
    public Inbox read(@CookieValue(name = "JWT_COOKIE", required = false) String token, @RequestParam(required = false) UUID id) {
        String username = username(token);
        if (id == null) {
            notifications.readAll(username, Instant.now());
        } else {
            notifications.read(username, id, Instant.now());
        }
        return inbox(username);
    }

    private Inbox inbox(String username) {
        return new Inbox(notifications.countByUsernameAndReadAtIsNull(username),
                notifications.findTop50ByUsernameOrderByCreatedAtDesc(username).stream().map(NotificationController::item).toList());
    }

    private static Item item(StoredNotification n) {
        return new Item(n.getId(), n.getKind(), n.getTitle(), n.getMessage(), n.getLink(), n.getCreatedAt().toString(), n.getReadAt() != null);
    }

    private String username(String token) {
        try {
            String username = token == null ? null : jwtUtil.getUsername(token);
            if (username != null && !username.isBlank()) {
                return username;
            }
        } catch (RuntimeException e) {
            // An expired or forged token: not signed in.
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }
}
