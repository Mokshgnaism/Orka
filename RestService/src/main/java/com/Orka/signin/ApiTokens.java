package com.Orka.signin;

import com.Orka.repository.ApiTokenRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Makes, recognises and withdraws the tokens programs use instead of a sign-in code. */
@Service
public class ApiTokens {
    /** Makes a token that was leaked easy to find, also for the scanners of code hosts. */
    public static final String PREFIX = "orka_";
    static final int MAX_TOKENS = 20;
    static final int MAX_DAYS = 365;

    private final ApiTokenRepository tokens;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public ApiTokens(ApiTokenRepository tokens) {
        this(tokens, Clock.systemUTC());
    }

    ApiTokens(ApiTokenRepository tokens, Clock clock) {
        this.tokens = tokens;
        this.clock = clock;
    }

    /** @return the token itself, for the only time */
    @Transactional
    public String create(String owner, String givenName, int days) {
        String name = givenName == null ? "" : givenName.strip();
        if (name.isEmpty() || name.length() > 60) {
            throw new SignInException(HttpStatus.BAD_REQUEST, "Say in 1 to 60 characters what the token is for.");
        }
        if (days < 1 || days > MAX_DAYS) {
            throw new SignInException(HttpStatus.BAD_REQUEST, "A token can last 1 to " + MAX_DAYS + " days.");
        }
        Instant now = clock.instant();
        List<ApiToken> all = tokens.findByOwnerOrderByCreatedAtDesc(owner);
        List<ApiToken> expired = all.stream().filter(token -> !token.getExpiresAt().isAfter(now)).toList();
        if (all.size() - expired.size() >= MAX_TOKENS) {
            throw new SignInException(HttpStatus.CONFLICT, "You have " + MAX_TOKENS + " tokens. Delete some first.");
        }
        tokens.deleteAll(expired);
        byte[] secret = new byte[32];
        random.nextBytes(secret);
        String value = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        ApiToken token = new ApiToken();
        token.setOwner(owner);
        token.setName(name);
        token.setHash(hash(value));
        token.setCreatedAt(now);
        token.setExpiresAt(now.plus(Duration.ofDays(days)));
        tokens.save(token);
        return value;
    }

    /** @return whom the token stands for, unless it is unknown, withdrawn or expired */
    @Transactional
    public Optional<String> owner(String value) {
        if (value == null || !value.startsWith(PREFIX)) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        return tokens.findByHash(hash(value)).filter(token -> token.getExpiresAt().isAfter(now)).map(token -> {
            // Not at every request: this is to spot tokens that nobody uses.
            if (token.getLastUsedAt() == null || token.getLastUsedAt().isBefore(now.minus(Duration.ofMinutes(10)))) {
                token.setLastUsedAt(now);
            }
            return token.getOwner();
        });
    }

    public List<ApiToken> of(String owner) {
        return tokens.findByOwnerOrderByCreatedAtDesc(owner);
    }

    @Transactional
    public void delete(String owner, UUID id) {
        tokens.findByIdAndOwner(id, owner).ifPresent(tokens::delete);
    }

    /** A plain hash is enough for 256 random bits; there is nothing to guess. */
    static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
