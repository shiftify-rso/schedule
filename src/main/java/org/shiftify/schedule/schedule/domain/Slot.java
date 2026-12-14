package org.shiftify.schedule.schedule.domain;

import java.util.UUID;

public record Slot(UUID positionId, int count) {
}
