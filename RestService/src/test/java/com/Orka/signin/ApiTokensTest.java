package com.Orka.signin;

import com.Orka.repository.ApiTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ApiTokensTest {
    private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");
    private final List<ApiToken> stored = new ArrayList<>();
    private final ApiTokenRepository repository = mock(ApiTokenRepository.class);
    private final ApiTokens tokens = at(NOW);

    private ApiTokens at(Instant when) {
        return new ApiTokens(repository, Clock.fixed(when, ZoneOffset.UTC));
    }

    @BeforeEach
    void setUp() {
        when(repository.save(any())).thenAnswer(call -> { stored.add(call.getArgument(0)); return call.getArgument(0); });
        when(repository.findByHash(anyString())).thenAnswer(call -> stored.stream().filter(token -> token.getHash().equals(call.getArgument(0))).findFirst());
        when(repository.findByOwnerOrderByCreatedAtDesc(anyString())).thenAnswer(call -> stored.stream().filter(token -> token.getOwner().equals(call.getArgument(0))).toList());
    }

    @Test
    void aTokenStandsForItsOwnerAndIsNotStored() {
        String value = tokens.create("ann", " Nightly build ", 30);
        assertEquals(Optional.of("ann"), tokens.owner(value));
        assertEquals("Nightly build", stored.getFirst().getName());
        assertEquals(NOW, stored.getFirst().getLastUsedAt());
        assertFalse(stored.getFirst().getHash().contains(value.substring(ApiTokens.PREFIX.length())));
        assertNotEquals(value, tokens.create("ann", "Another", 30));
    }

    @Test
    void anythingElseStandsForNobody() {
        String value = tokens.create("ann", "Build", 30);
        for (String wrong : new String[]{null, "", "orka_", value + "x", value.substring(1), stored.getFirst().getHash()}) {
            assertEquals(Optional.empty(), tokens.owner(wrong), wrong);
        }
    }

    @Test
    void aTokenEnds() {
        String value = tokens.create("ann", "Build", 30);
        assertTrue(at(NOW.plus(Duration.ofDays(30)).minusSeconds(1)).owner(value).isPresent());
        assertTrue(at(NOW.plus(Duration.ofDays(30))).owner(value).isEmpty());
    }

    @Test
    void aTokenNeedsANameAndAnEnd() {
        assertThrows(SignInException.class, () -> tokens.create("ann", " ", 30));
        assertThrows(SignInException.class, () -> tokens.create("ann", "x".repeat(61), 30));
        assertThrows(SignInException.class, () -> tokens.create("ann", "Build", 0));
        assertThrows(SignInException.class, () -> tokens.create("ann", "Build", 366));
    }

    @Test
    void thereIsALimitThatExpiredTokensDoNotCountFor() {
        for (int i = 0; i < ApiTokens.MAX_TOKENS; i++) {
            tokens.create("ann", "Build " + i, 1);
        }
        assertThrows(SignInException.class, () -> tokens.create("ann", "One more", 1));
        at(NOW.plus(Duration.ofDays(2))).create("ann", "Later", 1);
        verify(repository).deleteAll(argThat(all -> ((List<?>) all).size() == ApiTokens.MAX_TOKENS));
    }
}
