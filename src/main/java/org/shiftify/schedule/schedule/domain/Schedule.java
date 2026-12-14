package org.shiftify.schedule.schedule.domain;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A schedule for an inclusive date period. {@code version} counts every change (draft edits too) and is the ETag;
 * publishing will bump it as well. An empty {@code departmentIds} means the whole organization.
 */
public record Schedule(UUID id, List<UUID> departmentIds, LocalDate periodStart, LocalDate periodEnd, Status status,
                       int version, @Nullable Instant publishedAt, Validation validation) {
    public enum Status { DRAFT, PUBLISHED }

    public Schedule {
        departmentIds = List.copyOf(departmentIds);
    }
}
