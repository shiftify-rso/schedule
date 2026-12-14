package org.shiftify.schedule.schedule.application;

import org.shiftify.schedule.schedule.domain.Assignment;
import org.shiftify.schedule.schedule.domain.Schedule;
import org.shiftify.schedule.schedule.domain.Shift;
import org.shiftify.schedule.schedule.domain.Validation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Schedule storage; every method runs inside the caller's transaction and sees one organization only. */
public interface ScheduleStore {
    List<Schedule> list(UUID orgId, boolean includeDrafts);

    Optional<Schedule> find(UUID orgId, UUID scheduleId);

    /** Like {@link #find}, and locks the schedule until the transaction ends, so edits of one schedule queue up. */
    Optional<Schedule> lock(UUID orgId, UUID scheduleId);

    void insert(UUID orgId, Schedule schedule);

    void insert(UUID orgId, Shift shift);

    List<Shift> shifts(UUID orgId, UUID scheduleId);

    Optional<Shift> shift(UUID orgId, UUID scheduleId, UUID shiftId);

    List<Assignment> assignments(UUID orgId, UUID scheduleId);

    long assigned(UUID orgId, UUID shiftId, UUID positionId);

    /** @return false when the employee is already on the shift */
    boolean insert(UUID orgId, Assignment assignment);

    Optional<Assignment> deleteAssignment(UUID orgId, UUID scheduleId, UUID assignmentId);

    /** Counts a change: version + 1, and the validation is unknown until the new version is validated. */
    int changed(UUID orgId, UUID scheduleId);

    /** Stores a validation of {@code version}; does nothing if the schedule changed meanwhile. */
    void validated(UUID orgId, UUID scheduleId, int version, Validation validation);
}
