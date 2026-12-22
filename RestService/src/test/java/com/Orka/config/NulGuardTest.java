package com.Orka.config;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class NulGuardTest {
    private static boolean hasNul(String json) {
        return NulGuard.hasNul(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void theCharacterIsFoundHoweverItIsWritten() {
        assertThat(hasNul("{\"a\":\"x\\u0000\"}")).isTrue();
        assertThat(hasNul("{\"a\":\"x\0\"}")).isTrue();
    }

    @Test
    void textThatOnlySpeaksOfItIsFine() {
        assertThat(hasNul("{\"command\":\"printf '\\\\u0000'\"}")).isFalse();
        assertThat(hasNul("{\"a\":\"\\u00e9 \\u0001 u0000\"}")).isFalse();
        assertThat(hasNul("\\")).isFalse();
    }
}
