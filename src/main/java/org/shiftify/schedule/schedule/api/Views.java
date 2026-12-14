package org.shiftify.schedule.schedule.api;

import org.jspecify.annotations.Nullable;
import org.shiftify.schedule.schedule.domain.Assignment;
import org.shiftify.schedule.schedule.domain.Schedule;
import org.shiftify.schedule.schedule.domain.Shift;
import org.shiftify.schedule.schedule.domain.Slot;
import org.shiftify.schedule.schedule.domain.Validation;
import org.shiftify.schedule.schedule.domain.Violation;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Request and response bodies (snake_case JSON). Times are answered in the organization's zone. */
final class Views {
    private Views() {
    }

    record CreateSchedule(@Nullable LocalDate periodStart, @Nullable LocalDate periodEnd,
                          @Nullable List<UUID> departmentIds) {
    }

    record CreateShift(@Nullable OffsetDateTime startsAt, @Nullable OffsetDateTime endsAt, @Nullable UUID departmentId,
                       @Nullable List<Slot> slots) {
    }

    record CreateAssignment(@Nullable UUID positionId, @Nullable UUID employeeId) {
    }

    record ScheduleView(UUID id, List<UUID> departmentIds, LocalDate periodStart, LocalDate periodEnd, String status,
                        int version, @Nullable OffsetDateTime publishedAt, ValidationView validation) {
        static ScheduleView of(Schedule schedule, ZoneId zone) {
            return new ScheduleView(schedule.id(), schedule.departmentIds(), schedule.periodStart(),
                    schedule.periodEnd(), lower(schedule.status()), schedule.version(),
                    at(schedule.publishedAt(), zone), ValidationView.of(schedule.validation(), zone));
        }
    }

    record ValidationView(String status, boolean canPublish, List<Violation> violations,
                          @Nullable OffsetDateTime validatedAt) {
        static ValidationView of(Validation validation, ZoneId zone) {
            return new ValidationView(lower(validation.status()), validation.canPublish(), validation.violations(),
                    at(validation.validatedAt(), zone));
        }
    }

    record ShiftView(UUID id, UUID scheduleId, OffsetDateTime startsAt, OffsetDateTime endsAt,
                     @Nullable UUID departmentId, List<Slot> slots) {
        static ShiftView of(Shift shift, ZoneId zone) {
            return new ShiftView(shift.id(), shift.scheduleId(), at(shift.start(), zone), at(shift.end(), zone),
                    shift.departmentId(), shift.slots());
        }
    }

    record AssignmentView(UUID id, UUID scheduleId, UUID shiftId, UUID positionId, UUID employeeId, boolean locked) {
        static AssignmentView of(Assignment assignment) {
            return new AssignmentView(assignment.id(), assignment.scheduleId(), assignment.shiftId(),
                    assignment.positionId(), assignment.employeeId(), assignment.locked());
        }
    }

    /** The answer to an edit: what changed, the schedule version it made, and that version's validation. */
    record ShiftChange(ShiftView shift, int version, ValidationView validation) {
    }

    record AssignmentChange(AssignmentView assignment, int version, ValidationView validation) {
    }

    static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    static @Nullable OffsetDateTime at(@Nullable Instant instant, ZoneId zone) {
        return instant == null ? null : instant.atZone(zone).toOffsetDateTime();
    }
}
