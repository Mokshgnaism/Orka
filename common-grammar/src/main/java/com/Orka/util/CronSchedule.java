package com.Orka.util;

import org.springframework.scheduling.support.CronExpression;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** Schedules written as in crontab: minute, hour, day of month, month, day of week. Also @hourly, @daily, @weekly, @monthly. */
public final class CronSchedule {
    private CronSchedule() {
    }

    /**
     * @return the first time after the given one
     * @throws IllegalArgumentException when it is not a schedule, or one that never comes
     */
    public static Instant next(String cron, String zone, Instant after) {
        String text = cron.trim();
        if (!text.startsWith("@") && text.split("\\s+").length != 5) {
            throw new IllegalArgumentException("a schedule has five parts: minute, hour, day of month, month and day of week");
        }
        ZonedDateTime next;
        try {
            next = CronExpression.parse(text.startsWith("@") ? text : "0 " + text)
                    .next(after.atZone(zone == null || zone.isBlank() ? ZoneId.of("UTC") : ZoneId.of(zone)));
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("unknown time zone: " + zone);
        }
        if (next == null) {
            throw new IllegalArgumentException("this schedule never comes: " + cron);
        }
        return next.toInstant();
    }
}
