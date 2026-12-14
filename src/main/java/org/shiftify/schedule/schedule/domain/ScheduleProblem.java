package org.shiftify.schedule.schedule.domain;

import org.jspecify.annotations.Nullable;

/** A request the service refuses; answered as problem+json with {@code code} and, when one input is at fault, {@code field}. */
public class ScheduleProblem extends RuntimeException {
    public enum Kind { INVALID, NOT_FOUND, CONFLICT, FORBIDDEN }

    private final Kind kind;
    private final String code;
    private final @Nullable String field;

    public ScheduleProblem(Kind kind, String code, @Nullable String field, String detail) {
        super(detail);
        this.kind = kind;
        this.code = code;
        this.field = field;
    }

    public static ScheduleProblem invalid(String field, String code, String detail) {
        return new ScheduleProblem(Kind.INVALID, code, field, detail);
    }

    public static ScheduleProblem notFound(String code, String detail) {
        return new ScheduleProblem(Kind.NOT_FOUND, code, null, detail);
    }

    public static ScheduleProblem conflict(String code, String detail) {
        return new ScheduleProblem(Kind.CONFLICT, code, null, detail);
    }

    public Kind kind() {
        return kind;
    }

    public String code() {
        return code;
    }

    public @Nullable String field() {
        return field;
    }
}
