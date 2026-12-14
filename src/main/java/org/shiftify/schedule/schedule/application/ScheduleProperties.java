package org.shiftify.schedule.schedule.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.ZoneId;

/**
 * {@code timeZone}: the organization's zone for dates, weeks and the schedule period. One configured zone for now;
 * later the organization's own (general SPEC §2) once staff serves organizations.
 */
@ConfigurationProperties("schedule")
public record ScheduleProperties(ZoneId timeZone) {
    public ScheduleProperties {
        timeZone = timeZone == null ? ZoneId.of("Europe/Ljubljana") : timeZone;
    }
}
