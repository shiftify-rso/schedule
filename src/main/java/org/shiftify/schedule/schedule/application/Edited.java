package org.shiftify.schedule.schedule.application;

import org.shiftify.schedule.schedule.domain.Validation;

/** The result of an edit, the schedule version it produced, and that version's validation. */
public record Edited<T>(T value, int version, Validation validation) {
}
