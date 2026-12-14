package org.shiftify.schedule.schedule.domain;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;

/**
 * The latest validation of a schedule. {@code UNAVAILABLE}: rules couldn't be asked, so nothing is known; never
 * treat it as clean. A schedule can be published only when no hard violation is known.
 */
public record Validation(Status status, List<Violation> violations, @Nullable Instant validatedAt) {
    public enum Status { VALID, VIOLATIONS, UNAVAILABLE }

    public static final Validation UNAVAILABLE = new Validation(Status.UNAVAILABLE, List.of(), null);

    public Validation {
        violations = List.copyOf(violations);
    }

    public static Validation of(List<Violation> violations, Instant at) {
        return new Validation(violations.isEmpty() ? Status.VALID : Status.VIOLATIONS, violations, at);
    }

    public boolean canPublish() {
        return status != Status.UNAVAILABLE && violations.stream().noneMatch(Violation::hard);
    }
}
