package org.shiftify.schedule.schedule.application;

import org.shiftify.schedule.schedule.domain.Assignment;
import org.shiftify.schedule.schedule.domain.Shift;

import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Everything rules needs to validate one version of a schedule. */
public record ValidationSnapshot(UUID scheduleId, ZoneId zone, List<Shift> shifts, List<Assignment> assignments) {
}
