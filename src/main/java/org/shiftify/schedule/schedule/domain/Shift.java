package org.shiftify.schedule.schedule.domain;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A shift; may cross midnight. {@code departmentId} is optional until staff serves departments. */
public record Shift(UUID id, UUID scheduleId, Instant start, Instant end, @Nullable UUID departmentId, List<Slot> slots) {
    public Shift {
        slots = List.copyOf(slots);
    }
}
