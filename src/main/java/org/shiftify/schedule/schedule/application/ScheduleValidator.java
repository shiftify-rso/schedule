package org.shiftify.schedule.schedule.application;

import org.shiftify.schedule.schedule.domain.Violation;

import java.util.List;

/** Asks rules for the violations of a snapshot, with the caller's token. Any exception means "unknown". */
public interface ScheduleValidator {
    List<Violation> validate(ValidationSnapshot snapshot, String accessToken);
}
