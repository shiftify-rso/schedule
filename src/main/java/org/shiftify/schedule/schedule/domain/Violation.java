package org.shiftify.schedule.schedule.domain;

/** A rule violation as rules reported it. */
public record Violation(String ruleId, String ruleType, boolean hard, String employeeId, String shiftId, String message) {
}
