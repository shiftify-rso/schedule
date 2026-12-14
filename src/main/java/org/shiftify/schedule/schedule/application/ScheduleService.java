package org.shiftify.schedule.schedule.application;

import org.jspecify.annotations.Nullable;
import org.shiftify.schedule.schedule.domain.Assignment;
import org.shiftify.schedule.schedule.domain.Schedule;
import org.shiftify.schedule.schedule.domain.ScheduleProblem;
import org.shiftify.schedule.schedule.domain.Shift;
import org.shiftify.schedule.schedule.domain.Slot;
import org.shiftify.schedule.schedule.domain.Validation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * Drafts, shifts and assignments. An edit is committed first; rules then validates the committed version outside
 * any transaction, and the result is stored in a second short transaction. So a slow or broken rules never holds a
 * database connection or lock, and never undoes an edit: it only leaves the validation {@code UNAVAILABLE}.
 */
@Service
public class ScheduleService {
    private static final Logger LOG = LoggerFactory.getLogger(ScheduleService.class);
    private static final Duration LONGEST_SHIFT = Duration.ofHours(24);

    private final ScheduleStore store;
    private final ScheduleValidator validator;
    private final TransactionOperations transactions;
    private final TransactionOperations readOnly;
    private final ZoneId zone;
    private final Clock clock;

    ScheduleService(ScheduleStore store, ScheduleValidator validator, TransactionTemplate transactions,
                    ScheduleProperties properties, Clock clock) {
        this.store = store;
        this.validator = validator;
        this.transactions = transactions;
        this.readOnly = readOnlyOf(transactions);
        this.zone = properties.timeZone();
        this.clock = clock;
    }

    public ZoneId zone() {
        return zone;
    }

    public List<Schedule> list(UUID orgId, boolean manager) {
        return readOnly.execute(status -> store.list(orgId, manager));
    }

    /** A schedule the caller may see: employees see published schedules only. */
    public Schedule get(UUID orgId, UUID scheduleId, boolean manager) {
        return readOnly.execute(status -> visible(orgId, scheduleId, manager));
    }

    public List<Shift> shifts(UUID orgId, UUID scheduleId, boolean manager) {
        return readOnly.execute(status -> {
            visible(orgId, scheduleId, manager);
            return store.shifts(orgId, scheduleId);
        });
    }

    public List<Assignment> assignments(UUID orgId, UUID scheduleId, boolean manager) {
        return readOnly.execute(status -> {
            visible(orgId, scheduleId, manager);
            return store.assignments(orgId, scheduleId);
        });
    }

    /** A new draft has nothing assigned, so it is valid without asking rules. */
    public Schedule create(UUID orgId, @Nullable LocalDate periodStart, @Nullable LocalDate periodEnd,
                           @Nullable List<UUID> departmentIds) {
        if (periodStart == null) {
            throw ScheduleProblem.invalid("period_start", "FIELD_REQUIRED", "period_start is required.");
        }
        if (periodEnd == null) {
            throw ScheduleProblem.invalid("period_end", "FIELD_REQUIRED", "period_end is required.");
        }
        if (periodEnd.isBefore(periodStart) || periodEnd.isAfter(periodStart.plusDays(62))) {
            throw ScheduleProblem.invalid("period_end", "INVALID_PERIOD",
                    "period_end must be on or after period_start, and a period can't be longer than 63 days.");
        }
        var departments = departmentIds == null ? List.<UUID>of() : List.copyOf(new java.util.LinkedHashSet<>(departmentIds));
        var schedule = new Schedule(UUID.randomUUID(), departments, periodStart, periodEnd, Schedule.Status.DRAFT, 1,
                null, Validation.of(List.of(), clock.instant()));
        return transactions.execute(status -> {
            store.insert(orgId, schedule);
            return store.find(orgId, schedule.id()).orElseThrow();
        });
    }

    public Edited<Shift> addShift(UUID orgId, UUID scheduleId, String token, @Nullable Instant start,
                                  @Nullable Instant end, @Nullable UUID departmentId, @Nullable List<Slot> slots) {
        if (start == null) {
            throw ScheduleProblem.invalid("starts_at", "FIELD_REQUIRED", "starts_at is required.");
        }
        if (end == null) {
            throw ScheduleProblem.invalid("ends_at", "FIELD_REQUIRED", "ends_at is required.");
        }
        if (!start.isBefore(end) || Duration.between(start, end).compareTo(LONGEST_SHIFT) > 0) {
            throw ScheduleProblem.invalid("ends_at", "INVALID_SHIFT_TIME",
                    "A shift must end after it starts and last at most 24 hours.");
        }
        checkSlots(slots);
        return edit(orgId, scheduleId, token, schedule -> {
            var startDay = start.atZone(zone).toLocalDate();
            if (startDay.isBefore(schedule.periodStart()) || startDay.isAfter(schedule.periodEnd())) {
                throw ScheduleProblem.invalid("starts_at", "SHIFT_OUTSIDE_PERIOD",
                        "A shift must start within the schedule period (" + schedule.periodStart() + " to "
                                + schedule.periodEnd() + ", " + zone.getId() + ").");
            }
            if (departmentId != null && !schedule.departmentIds().isEmpty()
                    && !schedule.departmentIds().contains(departmentId)) {
                throw ScheduleProblem.invalid("department_id", "DEPARTMENT_NOT_IN_SCHEDULE",
                        "The department is not one of this schedule's departments.");
            }
            var shift = new Shift(UUID.randomUUID(), scheduleId, start, end, departmentId, slots);
            store.insert(orgId, shift);
            return shift;
        });
    }

    public Edited<Assignment> assign(UUID orgId, UUID scheduleId, UUID shiftId, String token,
                                     @Nullable UUID positionId, @Nullable UUID employeeId) {
        if (positionId == null) {
            throw ScheduleProblem.invalid("position_id", "FIELD_REQUIRED", "position_id is required.");
        }
        if (employeeId == null) {
            throw ScheduleProblem.invalid("employee_id", "FIELD_REQUIRED", "employee_id is required.");
        }
        return edit(orgId, scheduleId, token, schedule -> {
            var shift = store.shift(orgId, scheduleId, shiftId).orElseThrow(() ->
                    ScheduleProblem.notFound("SHIFT_NOT_FOUND", "There is no such shift in this schedule."));
            var slot = shift.slots().stream().filter(candidate -> candidate.positionId().equals(positionId)).findFirst()
                    .orElseThrow(() -> ScheduleProblem.invalid("position_id", "POSITION_NOT_ON_SHIFT",
                            "This shift has no slot for the position."));
            if (store.assigned(orgId, shiftId, positionId) >= slot.count()) {
                throw ScheduleProblem.conflict("SLOTS_FULL", "Every slot for this position on the shift is taken.");
            }
            var assignment = new Assignment(UUID.randomUUID(), scheduleId, shiftId, positionId, employeeId, false);
            if (!store.insert(orgId, assignment)) {
                throw ScheduleProblem.conflict("ALREADY_ASSIGNED", "The employee is already on this shift.");
            }
            return assignment;
        });
    }

    public Edited<Assignment> unassign(UUID orgId, UUID scheduleId, UUID assignmentId, String token) {
        return edit(orgId, scheduleId, token, schedule -> store.deleteAssignment(orgId, scheduleId, assignmentId)
                .orElseThrow(() -> ScheduleProblem.notFound("ASSIGNMENT_NOT_FOUND",
                        "There is no such assignment in this schedule.")));
    }

    private <T> Edited<T> edit(UUID orgId, UUID scheduleId, String token, Function<Schedule, T> change) {
        var committed = transactions.execute(status -> {
            var schedule = store.lock(orgId, scheduleId).orElseThrow(ScheduleService::scheduleNotFound);
            if (schedule.status() != Schedule.Status.DRAFT) {
                throw ScheduleProblem.conflict("NOT_DRAFT", "Only drafts can be edited for now.");
            }
            var value = change.apply(schedule);
            var version = store.changed(orgId, scheduleId);
            var snapshot = new ValidationSnapshot(scheduleId, zone, store.shifts(orgId, scheduleId),
                    store.assignments(orgId, scheduleId));
            return new Committed<>(value, version, snapshot);
        });
        var validation = validate(committed.snapshot(), token);
        try {
            transactions.executeWithoutResult(status ->
                    store.validated(orgId, scheduleId, committed.version(), validation));
        } catch (DataAccessException failed) {
            LOG.warn("Could not store the validation of schedule {} v{}", scheduleId, committed.version(), failed);
        }
        return new Edited<>(committed.value(), committed.version(), validation);
    }

    private Validation validate(ValidationSnapshot snapshot, String token) {
        if (snapshot.assignments().isEmpty()) {
            return Validation.of(List.of(), clock.instant());
        }
        try {
            return Validation.of(validator.validate(snapshot, token), clock.instant());
        } catch (RuntimeException unavailable) {
            LOG.warn("Validation of schedule {} unavailable: {}", snapshot.scheduleId(), unavailable.toString());
            return Validation.UNAVAILABLE;
        }
    }

    private Schedule visible(UUID orgId, UUID scheduleId, boolean manager) {
        return store.find(orgId, scheduleId)
                .filter(schedule -> manager || schedule.status() == Schedule.Status.PUBLISHED)
                .orElseThrow(ScheduleService::scheduleNotFound);
    }

    private static void checkSlots(@Nullable List<Slot> slots) {
        if (slots == null || slots.isEmpty()) {
            throw ScheduleProblem.invalid("slots", "INVALID_SLOTS", "A shift needs at least one slot.");
        }
        var positions = new HashSet<UUID>();
        for (int index = 0; index < slots.size(); index++) {
            var slot = slots.get(index);
            if (slot == null || slot.positionId() == null) {
                throw ScheduleProblem.invalid("slots[" + index + "].position_id", "FIELD_REQUIRED", "position_id is required.");
            }
            if (slot.count() < 1 || slot.count() > 50) {
                throw ScheduleProblem.invalid("slots[" + index + "].count", "INVALID_SLOTS", "count must be from 1 to 50.");
            }
            if (!positions.add(slot.positionId())) {
                throw ScheduleProblem.invalid("slots[" + index + "].position_id", "INVALID_SLOTS",
                        "Each position may appear once per shift.");
            }
        }
    }

    private static ScheduleProblem scheduleNotFound() {
        return ScheduleProblem.notFound("SCHEDULE_NOT_FOUND", "There is no such schedule in your organization.");
    }

    private static TransactionOperations readOnlyOf(TransactionTemplate transactions) {
        var readOnly = new TransactionTemplate(transactions.getTransactionManager());
        readOnly.setReadOnly(true);
        return readOnly;
    }

    private record Committed<T>(T value, int version, ValidationSnapshot snapshot) {
    }
}
