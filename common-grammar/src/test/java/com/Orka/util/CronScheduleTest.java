package com.Orka.util;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CronScheduleTest {
    private static final Instant NOON = Instant.parse("2026-12-22T12:00:00Z");

    @Test
    void theTimeIsThatOfTheGivenZone() {
        assertThat(CronSchedule.next("30 9 * * *", "Asia/Kolkata", NOON)).isEqualTo(Instant.parse("2026-12-23T04:00:00Z"));
        assertThat(CronSchedule.next("@hourly", "", NOON)).isEqualTo(Instant.parse("2026-12-22T13:00:00Z"));
    }

    @Test
    void whatIsNoScheduleIsRefused() {
        for (String bad : new String[]{"", "* * * *", "0 30 9 * * *", "61 * * * *", "@sometimes", "0 0 31 2 *"}) {
            assertThatThrownBy(() -> CronSchedule.next(bad, "UTC", NOON)).as(bad).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> CronSchedule.next("@daily", "Mars/Base", NOON)).isInstanceOf(IllegalArgumentException.class);
    }
}
