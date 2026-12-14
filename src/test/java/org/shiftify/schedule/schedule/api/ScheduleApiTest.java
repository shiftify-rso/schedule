package org.shiftify.schedule.schedule.api;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.shiftify.schedule.ScheduleServiceTest;
import org.shiftify.schedule.schedule.domain.Violation;

import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ScheduleApiTest extends ScheduleServiceTest {
    final String manager = token("manager", org);
    final UUID barista = UUID.randomUUID();
    final UUID ana = UUID.randomUUID();
    final UUID bor = UUID.randomUUID();

    @BeforeEach
    void healthyRules() {
        rules.down.set(false);
        rules.violations = List.of();
        rules.asked.clear();
    }

    String draft() throws Exception {
        var created = send("POST", "/v1/schedules", manager, Map.of("period_start", "2026-12-14", "period_end", "2026-12-20"));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        assertThat(created.headers().firstValue("ETag")).hasValue("\"1\"");
        assertThat(body(created).path("validation").path("status").asString()).isEqualTo("valid");
        return body(created).path("id").asString();
    }

    HttpResponse<String> shift(String schedule, String start, String end, int baristas) throws Exception {
        return send("POST", "/v1/schedules/" + schedule + "/shifts", manager, Map.of("starts_at", start, "ends_at", end,
                "slots", List.of(Map.of("position_id", barista, "count", baristas))));
    }

    String shiftId(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return body(response).path("shift").path("id").asString();
    }

    HttpResponse<String> assign(String schedule, String shift, UUID employee) throws Exception {
        return send("POST", "/v1/schedules/" + schedule + "/shifts/" + shift + "/assignments", manager,
                Map.of("position_id", barista, "employee_id", employee));
    }

    @Test
    void aManagerBuildsADraftThatEmployeesCantSee() throws Exception {
        var schedule = draft();
        var shift = shiftId(shift(schedule, "2026-12-14T08:00:00+01:00", "2026-12-14T16:00:00+01:00", 2));
        var assigned = assign(schedule, shift, ana);
        assertThat(assigned.statusCode()).as(assigned.body()).isEqualTo(201);
        assertThat(body(assigned).path("version").asInt()).isEqualTo(3);
        assertThat(body(assigned).path("validation").path("status").asString()).isEqualTo("valid");
        assertThat(body(assigned).path("validation").path("can_publish").asBoolean()).isTrue();

        var read = send("GET", "/v1/schedules/" + schedule, manager, null);
        assertThat(read.headers().firstValue("ETag")).hasValue("\"3\"");
        assertThat(body(send("GET", "/v1/schedules/" + schedule + "/assignments", manager, null)).size()).isEqualTo(1);

        var employee = token("employee", org);
        assertThat(send("GET", "/v1/schedules/" + schedule, employee, null).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/v1/schedules/" + schedule + "/shifts", employee, null).statusCode()).isEqualTo(404);
        assertThat(body(send("GET", "/v1/schedules", employee, null)).size()).isZero();
        assertThat(send("POST", "/v1/schedules", employee, Map.of("period_start", "2026-12-14", "period_end", "2026-12-20"))
                .statusCode()).isEqualTo(403);
    }

    @Test
    void anotherOrganizationSeesNothing() throws Exception {
        var schedule = draft();
        var shift = shiftId(shift(schedule, "2026-12-14T08:00:00+01:00", "2026-12-14T16:00:00+01:00", 1));
        var other = token("manager", UUID.randomUUID());
        assertThat(send("GET", "/v1/schedules/" + schedule, other, null).statusCode()).isEqualTo(404);
        assertThat(body(send("GET", "/v1/schedules", other, null)).size()).isZero();
        var foreign = send("POST", "/v1/schedules/" + schedule + "/shifts/" + shift + "/assignments", other,
                Map.of("position_id", barista, "employee_id", ana));
        assertThat(foreign.statusCode()).isEqualTo(404);
        assertThat(body(foreign).path("code").asString()).isEqualTo("SCHEDULE_NOT_FOUND");
    }

    @Test
    void shiftsMayCrossMidnightButStayInThePeriod() throws Exception {
        var schedule = draft();
        var night = shift(schedule, "2026-12-20T22:00:00+01:00", "2026-12-21T06:00:00+01:00", 1);
        assertThat(night.statusCode()).as(night.body()).isEqualTo(201);
        // Answered in the organization's zone, whatever offset the client sent.
        var utc = shift(schedule, "2026-12-15T07:00:00Z", "2026-12-15T15:00:00Z", 1);
        assertThat(body(utc).path("shift").path("starts_at").asString()).isEqualTo("2026-12-15T08:00:00+01:00");

        var outside = shift(schedule, "2026-12-21T08:00:00+01:00", "2026-12-21T16:00:00+01:00", 1);
        assertThat(outside.statusCode()).isEqualTo(400);
        assertThat(body(outside).path("code").asString()).isEqualTo("SHIFT_OUTSIDE_PERIOD");
        assertThat(body(outside).path("field").asString()).isEqualTo("starts_at");

        var backwards = shift(schedule, "2026-12-15T16:00:00+01:00", "2026-12-15T08:00:00+01:00", 1);
        assertThat(body(backwards).path("code").asString()).isEqualTo("INVALID_SHIFT_TIME");
        var noSlots = send("POST", "/v1/schedules/" + schedule + "/shifts", manager,
                Map.of("starts_at", "2026-12-15T08:00:00+01:00", "ends_at", "2026-12-15T16:00:00+01:00", "slots", List.of()));
        assertThat(body(noSlots).path("field").asString()).isEqualTo("slots");
    }

    @Test
    void slotsLimitAssignmentsAndAnEmployeeIsOnAShiftOnce() throws Exception {
        var schedule = draft();
        var shift = shiftId(shift(schedule, "2026-12-14T08:00:00+01:00", "2026-12-14T16:00:00+01:00", 1));
        assertThat(assign(schedule, shift, ana).statusCode()).isEqualTo(201);
        var full = assign(schedule, shift, bor);
        assertThat(full.statusCode()).isEqualTo(409);
        assertThat(body(full).path("code").asString()).isEqualTo("SLOTS_FULL");

        var two = shiftId(shift(schedule, "2026-12-15T08:00:00+01:00", "2026-12-15T16:00:00+01:00", 2));
        assertThat(assign(schedule, two, ana).statusCode()).isEqualTo(201);
        var again = assign(schedule, two, ana);
        assertThat(again.statusCode()).isEqualTo(409);
        assertThat(body(again).path("code").asString()).isEqualTo("ALREADY_ASSIGNED");

        var unknownPosition = send("POST", "/v1/schedules/" + schedule + "/shifts/" + two + "/assignments", manager,
                Map.of("position_id", UUID.randomUUID(), "employee_id", bor));
        assertThat(body(unknownPosition).path("code").asString()).isEqualTo("POSITION_NOT_ON_SHIFT");
    }

    @Test
    void anEditIsKeptWhenRulesIsDown() throws Exception {
        var schedule = draft();
        var shift = shiftId(shift(schedule, "2026-12-14T08:00:00+01:00", "2026-12-14T16:00:00+01:00", 1));
        rules.down.set(true);
        var assigned = assign(schedule, shift, ana);
        assertThat(assigned.statusCode()).as(assigned.body()).isEqualTo(201);
        assertThat(body(assigned).path("validation").path("status").asString()).isEqualTo("unavailable");
        assertThat(body(assigned).path("validation").path("can_publish").asBoolean()).isFalse();
        assertThat(body(send("GET", "/v1/schedules/" + schedule + "/assignments", manager, null)).size()).isEqualTo(1);
        assertThat(body(send("GET", "/v1/schedules/" + schedule, manager, null)).path("validation").path("status")
                .asString()).isEqualTo("unavailable");

        rules.down.set(false);
        var removed = send("DELETE", "/v1/schedules/" + schedule + "/assignments/"
                + body(assigned).path("assignment").path("id").asString(), manager, null);
        assertThat(removed.statusCode()).isEqualTo(200);
        assertThat(body(removed).path("validation").path("status").asString()).isEqualTo("valid");
    }

    @Test
    void violationsAreStoredAndRulesGetsTheWholeSchedule() throws Exception {
        var schedule = draft();
        var department = UUID.randomUUID();
        var withDepartment = new HashMap<String, Object>(Map.of("starts_at", "2026-12-14T08:00:00+01:00",
                "ends_at", "2026-12-14T16:00:00+01:00", "department_id", department,
                "slots", List.of(Map.of("position_id", barista, "count", 1))));
        var shift = body(send("POST", "/v1/schedules/" + schedule + "/shifts", manager, withDepartment))
                .path("shift").path("id").asString();
        rules.violations = List.of(new Violation("default:max_hours_per_week", "max_hours_per_week", true,
                ana.toString(), shift, "46.0 h in the week of Mon 2026-12-14 exceeds 40 h"));
        var assigned = assign(schedule, shift, ana);
        var validation = body(assigned).path("validation");
        assertThat(validation.path("status").asString()).isEqualTo("violations");
        assertThat(validation.path("can_publish").asBoolean()).isFalse();
        assertThat(validation.path("violations").get(0).path("rule_type").asString()).isEqualTo("max_hours_per_week");

        var asked = rules.asked.getLast();
        assertThat(asked.zone()).isEqualTo(ZoneId.of("Europe/Ljubljana"));
        assertThat(asked.shifts()).singleElement().satisfies(s -> assertThat(s.departmentId()).isEqualTo(department));
        assertThat(asked.assignments()).singleElement().satisfies(a -> assertThat(a.employeeId()).isEqualTo(ana));

        var stored = body(send("GET", "/v1/schedules/" + schedule, manager, null)).path("validation");
        assertThat(stored.path("violations").get(0).path("message").asString()).contains("exceeds 40 h");
    }

    @Test
    void publishingIsNotImplementedYet() throws Exception {
        var publish = send("POST", "/v1/schedules/" + draft() + "/publish", manager, null);
        assertThat(publish.statusCode()).isEqualTo(501);
        assertThat(body(publish).path("code").asString()).isEqualTo("PUBLISH_NOT_IMPLEMENTED");
    }

    @Test
    void rowLevelSecurityIsForcedOnEveryTable() throws Exception {
        try (var db = DriverManager.getConnection(DATABASE.getJdbcUrl(), "schedule", "schedule");
             var query = db.prepareStatement("""
                     SELECT count(*) FROM pg_class
                      WHERE relname IN ('schedules', 'shifts', 'assignments', 'override_log') AND relforcerowsecurity
                     """)) {
            var row = query.executeQuery();
            assertThat(row.next()).isTrue();
            assertThat(row.getInt(1)).isEqualTo(4);
        }
    }
}
