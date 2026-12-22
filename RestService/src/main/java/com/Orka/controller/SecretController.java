package com.Orka.controller;

import com.Orka.entities.definition.Secret;
import com.Orka.repository.SecretRepository;
import com.Orka.user.User;
import com.Orka.util.SecretBox;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** One's own secrets for scripts. A value goes in and never comes out again, not even for its owner. */
@RestController
@RequestMapping("/api/secrets")
public class SecretController {
    static final int MAX_CHARACTERS = 10_000;
    static final int MAX_SECRETS = 100;
    private final SecretRepository secrets;
    private final SecretBox box;

    public SecretController(SecretRepository secrets, SecretBox box) {
        this.secrets = secrets;
        this.box = box;
    }

    public record Item(String name, String updatedAt) {
    }

    /** Its text never contains the value, so that no log can. */
    public record NewValue(String value) {
        @Override
        public String toString() {
            return "NewValue[...]";
        }
    }

    @GetMapping
    public Map<String, List<Item>> list(@AuthenticationPrincipal User user) {
        return Map.of("secrets", secrets.findByOwnerOrderByName(user.getUsername()).stream().map(secret -> new Item(secret.getName(), secret.getUpdatedAt().toString())).toList());
    }

    @PutMapping("/{name}")
    @Transactional
    public ResponseEntity<Map<String, String>> save(@AuthenticationPrincipal User user, @PathVariable String name, @RequestBody NewValue body) {
        if (!Secret.NAME.matcher(name).matches()) {
            return refuse(HttpStatus.BAD_REQUEST, "Use letters, digits and underscores for the name, and begin with a letter.");
        }
        if (body.value() == null || body.value().isEmpty() || body.value().length() > MAX_CHARACTERS) {
            return refuse(HttpStatus.BAD_REQUEST, "The value is missing or too long.");
        }
        if (!box.isReady()) {
            return refuse(HttpStatus.CONFLICT, "Secrets cannot be kept safe yet: ORKA_SECRET_KEY is not set in Orka's settings.");
        }
        Secret secret = secrets.findByOwnerAndName(user.getUsername(), name).orElse(null);
        if (secret == null) {
            if (secrets.findByOwnerOrderByName(user.getUsername()).size() >= MAX_SECRETS) {
                return refuse(HttpStatus.CONFLICT, "You have " + MAX_SECRETS + " secrets. Delete some first.");
            }
            secret = new Secret();
            secret.setOwner(user.getUsername());
            secret.setName(name);
        }
        secret.setSealed(box.seal(user.getUsername(), name, body.value()));
        secret.setUpdatedAt(Instant.now());
        secrets.save(secret);
        return ResponseEntity.ok(Map.of("name", name));
    }

    @DeleteMapping("/{name}")
    @Transactional
    public Map<String, Boolean> delete(@AuthenticationPrincipal User user, @PathVariable String name) {
        secrets.findByOwnerAndName(user.getUsername(), name).ifPresent(secrets::delete);
        return Map.of("deleted", true);
    }

    private static ResponseEntity<Map<String, String>> refuse(HttpStatus status, String why) {
        return ResponseEntity.status(status).body(Map.of("error", why));
    }
}
