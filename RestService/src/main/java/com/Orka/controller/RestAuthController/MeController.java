package com.Orka.controller.RestAuthController;

import com.Orka.repository.UserRepository;
import com.Orka.user.User;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in person and their settings. */
@RestController
public class MeController {
    private final UserRepository users;

    public MeController(UserRepository users) {
        this.users = users;
    }

    public record Me(String username, String email, boolean taskEmails) {
    }

    public record Session(Me user) {
    }

    public record Settings(boolean taskEmails) {
    }

    /** Who is signed in; {@code user} is null for nobody. Open to all, so that asking is not an error. */
    @GetMapping("/api/auth/session")
    @Transactional(readOnly = true)
    public Session session(@AuthenticationPrincipal Object principal) {
        return new Session(principal instanceof User user
                ? users.findByUsername(user.getUsername()).map(MeController::view).orElse(null) : null);
    }

    @PutMapping("/api/me")
    @Transactional
    public ResponseEntity<Me> change(@AuthenticationPrincipal User principal, @RequestBody Settings settings) {
        User user = users.findByUsername(principal.getUsername()).orElse(null);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        user.setTaskEmails(settings.taskEmails());
        return ResponseEntity.ok(view(user));
    }

    private static Me view(User user) {
        return new Me(user.getUsername(), user.getEmail(), user.wantsTaskEmails());
    }
}
