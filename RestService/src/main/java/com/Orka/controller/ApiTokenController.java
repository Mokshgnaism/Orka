package com.Orka.controller;

import com.Orka.signin.ApiTokens;
import com.Orka.signin.SignInException;
import com.Orka.user.User;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One's own tokens for programs. SecurityConfig lets nobody in here who uses a token: one must not make another. */
@RestController
@RequestMapping("/api/tokens")
public class ApiTokenController {
    private final ApiTokens tokens;

    public ApiTokenController(ApiTokens tokens) {
        this.tokens = tokens;
    }

    public record Item(UUID id, String name, String createdAt, String expiresAt, String lastUsedAt) {
    }

    public record NewToken(String name, Integer days) {
    }

    @GetMapping
    public Map<String, List<Item>> list(@AuthenticationPrincipal User user) {
        return Map.of("tokens", tokens.of(user.getUsername()).stream().map(token -> new Item(token.getId(), token.getName(), token.getCreatedAt().toString(),
                token.getExpiresAt().toString(), token.getLastUsedAt() == null ? "" : token.getLastUsedAt().toString())).toList());
    }

    @PostMapping
    public ResponseEntity<Map<String, String>> create(@AuthenticationPrincipal User user, @RequestBody NewToken body) {
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(Map.of("token", tokens.create(user.getUsername(), body.name(), body.days() == null ? 90 : body.days())));
    }

    @ExceptionHandler(SignInException.class)
    public ResponseEntity<Map<String, String>> refused(SignInException e) {
        return ResponseEntity.status(e.status()).body(Map.of("error", e.getMessage()));
    }

    @DeleteMapping("/{id}")
    public Map<String, Boolean> delete(@AuthenticationPrincipal User user, @PathVariable UUID id) {
        tokens.delete(user.getUsername(), id);
        return Map.of("deleted", true);
    }
}
