package org.shiftify.schedule.validation;

import org.junit.jupiter.api.Test;
import org.shiftify.schedule.schedule.application.ValidationSnapshot;
import org.shiftify.schedule.schedule.domain.Assignment;
import org.shiftify.schedule.schedule.domain.Shift;
import org.shiftify.schedule.schedule.domain.Slot;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RulesClientTest {

    @Test
    void theRequestCarriesTheWholeSnapshotAndTheZone() {
        var position = UUID.randomUUID();
        var department = UUID.randomUUID();
        var start = Instant.parse("2026-12-14T21:00:00.5Z");
        var withDepartment = new Shift(UUID.randomUUID(), UUID.randomUUID(), start, start.plusSeconds(8 * 3600),
                department, List.of(new Slot(position, 2)));
        var organizationWide = new Shift(UUID.randomUUID(), withDepartment.scheduleId(), start.plusSeconds(86_400),
                start.plusSeconds(86_400 + 3600), null, List.of(new Slot(position, 1)));
        var ana = new Assignment(UUID.randomUUID(), withDepartment.scheduleId(), withDepartment.id(), position,
                UUID.randomUUID(), false);
        var request = RulesClient.request(new ValidationSnapshot(withDepartment.scheduleId(),
                ZoneId.of("Europe/Ljubljana"), List.of(withDepartment, organizationWide), List.of(ana)));

        assertThat(request.getTimeZone()).isEqualTo("Europe/Ljubljana");
        assertThat(request.getShifts(0).getDepartmentId()).isEqualTo(department.toString());
        assertThat(request.getShifts(0).getStartsAt().getSeconds()).isEqualTo(start.getEpochSecond());
        assertThat(request.getShifts(0).getStartsAt().getNanos()).isEqualTo(500_000_000);
        assertThat(request.getShifts(0).getSlots(0).getCount()).isEqualTo(2);
        assertThat(request.getShifts(1).getDepartmentId()).isEmpty();
        assertThat(request.getAssignments(0).getPositionId()).isEqualTo(position.toString());
    }
}
