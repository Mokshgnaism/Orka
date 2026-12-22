package com.Orka.util;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

/** Signs and reads the tokens that say who a request comes from. All services must share one key. */
@Slf4j
@Component
public class JwtUtil {
    /** How long someone stays signed in; the cookie lasts as long. */
    public static final Duration SESSION = Duration.ofDays(7);
    private static final Duration SIGN_UP = Duration.ofMinutes(15);
    /** Public, so only good enough for a machine nobody else can reach. */
    private static final String DEVELOPMENT_KEY = "my-super-secret-key-that-is-at-least-32-bytes-long!";

    private final SecretKey key;

    public JwtUtil(@Value("${ORKA_JWT_SECRET:}") String secret) {
        if (secret.isBlank()) {
            log.warn("ORKA_JWT_SECRET is not set. Anyone who has read Orka's source code can sign in as anybody.");
        }
        this.key = Keys.hmacShaKeyFor((secret.isBlank() ? DEVELOPMENT_KEY : secret).getBytes(StandardCharsets.UTF_8));
    }

    public String getJwt(String email, String username) {
        return Jwts.builder()
                .claim("username", username)
                .claim("email", email)
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plus(SESSION)))
                .signWith(key)
                .compact();
    }

    /** Proves that its holder owns the email address, for choosing a username. It has no username, so it signs nobody in. */
    public String signUpTicket(String email) {
        return Jwts.builder()
                .claim("signUpEmail", email)
                .expiration(Date.from(Instant.now().plus(SIGN_UP)))
                .signWith(key)
                .compact();
    }

    /** @return the proven email address, or null when the ticket is not a valid one */
    public String signUpEmail(String ticket) {
        try {
            return getClaims(ticket).get("signUpEmail", String.class);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public Claims getClaims(String jwt) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(jwt).getPayload();
    }

    public String getUsername(String jwt) {
        return getClaims(jwt).get("username", String.class);
    }

    public String getEmail(String jwt) {
        return getClaims(jwt).get("email", String.class);
    }
}
