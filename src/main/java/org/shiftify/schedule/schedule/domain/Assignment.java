package org.shiftify.schedule.schedule.domain;

import java.util.UUID;

public record Assignment(UUID id, UUID scheduleId, UUID shiftId, UUID positionId, UUID employeeId, boolean locked) {
}
