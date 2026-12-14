package org.shiftify.schedule.schedule.persistence;

import org.shiftify.schedule.schedule.application.ScheduleStore;
import org.shiftify.schedule.schedule.domain.Assignment;
import org.shiftify.schedule.schedule.domain.Schedule;
import org.shiftify.schedule.schedule.domain.Shift;
import org.shiftify.schedule.schedule.domain.Slot;
import org.shiftify.schedule.schedule.domain.Validation;
import org.shiftify.schedule.schedule.domain.Violation;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** Every call first sets {@code app.org_id} for row-level security, for the rest of the transaction. */
@Repository
class JdbcScheduleStore implements ScheduleStore {
    private static final String SCHEDULE = """
            SELECT id, department_ids::text AS department_ids, period_start, period_end, status, version, published_at,
                   validation_status, validation_violations::text AS validation_violations, validated_at
              FROM schedules""";
    private static final String SHIFT = "SELECT id, schedule_id, starts_at, ends_at, department_id, slots::text AS slots FROM shifts";
    private static final String ASSIGNMENT = "SELECT id, schedule_id, shift_id, position_id, employee_id, locked FROM assignments";
    private static final TypeReference<List<UUID>> IDS = new TypeReference<>() { };
    private static final TypeReference<List<Slot>> SLOTS = new TypeReference<>() { };
    private static final TypeReference<List<Violation>> VIOLATIONS = new TypeReference<>() { };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    JdbcScheduleStore(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public List<Schedule> list(UUID orgId, boolean includeDrafts) {
        tenant(orgId);
        return jdbc.sql(SCHEDULE + (includeDrafts ? "" : " WHERE status = 'published'") + " ORDER BY period_start DESC, id")
                .query(this::schedule).list();
    }

    @Override
    public Optional<Schedule> find(UUID orgId, UUID scheduleId) {
        tenant(orgId);
        return jdbc.sql(SCHEDULE + " WHERE id = :id").param("id", scheduleId).query(this::schedule).optional();
    }

    @Override
    public Optional<Schedule> lock(UUID orgId, UUID scheduleId) {
        tenant(orgId);
        return jdbc.sql(SCHEDULE + " WHERE id = :id FOR UPDATE").param("id", scheduleId).query(this::schedule).optional();
    }

    @Override
    public void insert(UUID orgId, Schedule schedule) {
        tenant(orgId);
        jdbc.sql("""
                        INSERT INTO schedules (org_id, id, department_ids, period_start, period_end, validation_status,
                                               validated_at)
                        VALUES (:org, :id, CAST(:departments AS jsonb), :start, :end, :validation, :validatedAt)
                        """)
                .param("org", orgId)
                .param("id", schedule.id())
                .param("departments", json.writeValueAsString(schedule.departmentIds()))
                .param("start", schedule.periodStart())
                .param("end", schedule.periodEnd())
                .param("validation", schedule.validation().status().name().toLowerCase(Locale.ROOT))
                .param("validatedAt", timestamp(schedule.validation().validatedAt()))
                .update();
    }

    @Override
    public void insert(UUID orgId, Shift shift) {
        tenant(orgId);
        jdbc.sql("""
                        INSERT INTO shifts (org_id, id, schedule_id, starts_at, ends_at, department_id, slots)
                        VALUES (:org, :id, :schedule, :start, :end, :department, CAST(:slots AS jsonb))
                        """)
                .param("org", orgId)
                .param("id", shift.id())
                .param("schedule", shift.scheduleId())
                .param("start", timestamp(shift.start()))
                .param("end", timestamp(shift.end()))
                .param("department", shift.departmentId())
                .param("slots", json.writeValueAsString(shift.slots()))
                .update();
    }

    @Override
    public List<Shift> shifts(UUID orgId, UUID scheduleId) {
        tenant(orgId);
        return jdbc.sql(SHIFT + " WHERE schedule_id = :schedule ORDER BY starts_at, id")
                .param("schedule", scheduleId).query(this::shift).list();
    }

    @Override
    public Optional<Shift> shift(UUID orgId, UUID scheduleId, UUID shiftId) {
        tenant(orgId);
        return jdbc.sql(SHIFT + " WHERE schedule_id = :schedule AND id = :id")
                .param("schedule", scheduleId).param("id", shiftId).query(this::shift).optional();
    }

    @Override
    public List<Assignment> assignments(UUID orgId, UUID scheduleId) {
        tenant(orgId);
        return jdbc.sql(ASSIGNMENT + " WHERE schedule_id = :schedule ORDER BY shift_id, position_id, employee_id")
                .param("schedule", scheduleId).query(JdbcScheduleStore::assignment).list();
    }

    @Override
    public long assigned(UUID orgId, UUID shiftId, UUID positionId) {
        tenant(orgId);
        return jdbc.sql("SELECT count(*) FROM assignments WHERE shift_id = :shift AND position_id = :position")
                .param("shift", shiftId).param("position", positionId).query(Long.class).single();
    }

    @Override
    public boolean insert(UUID orgId, Assignment assignment) {
        tenant(orgId);
        try {
            jdbc.sql("""
                            INSERT INTO assignments (org_id, id, schedule_id, shift_id, position_id, employee_id, locked)
                            VALUES (:org, :id, :schedule, :shift, :position, :employee, :locked)
                            """)
                    .param("org", orgId)
                    .param("id", assignment.id())
                    .param("schedule", assignment.scheduleId())
                    .param("shift", assignment.shiftId())
                    .param("position", assignment.positionId())
                    .param("employee", assignment.employeeId())
                    .param("locked", assignment.locked())
                    .update();
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }

    @Override
    public Optional<Assignment> deleteAssignment(UUID orgId, UUID scheduleId, UUID assignmentId) {
        tenant(orgId);
        return jdbc.sql("""
                        DELETE FROM assignments WHERE schedule_id = :schedule AND id = :id
                        RETURNING id, schedule_id, shift_id, position_id, employee_id, locked
                        """)
                .param("schedule", scheduleId).param("id", assignmentId)
                .query(JdbcScheduleStore::assignment).optional();
    }

    @Override
    public int changed(UUID orgId, UUID scheduleId) {
        tenant(orgId);
        return jdbc.sql("""
                        UPDATE schedules
                           SET version = version + 1, updated_at = now(), validation_status = 'unavailable',
                               validation_violations = '[]'::jsonb, validated_at = NULL
                         WHERE id = :id
                        RETURNING version
                        """)
                .param("id", scheduleId).query(Integer.class).single();
    }

    @Override
    public void validated(UUID orgId, UUID scheduleId, int version, Validation validation) {
        tenant(orgId);
        jdbc.sql("""
                        UPDATE schedules
                           SET validation_status = :status, validation_violations = CAST(:violations AS jsonb),
                               validated_at = :at
                         WHERE id = :id AND version = :version
                        """)
                .param("status", validation.status().name().toLowerCase(Locale.ROOT))
                .param("violations", json.writeValueAsString(validation.violations()))
                .param("at", timestamp(validation.validatedAt()))
                .param("id", scheduleId)
                .param("version", version)
                .update();
    }

    private void tenant(UUID orgId) {
        jdbc.sql("SELECT set_config('app.org_id', :org, true)").param("org", orgId.toString()).query(String.class).single();
    }

    private Schedule schedule(ResultSet row, int number) throws SQLException {
        var validation = new Validation(
                Validation.Status.valueOf(row.getString("validation_status").toUpperCase(Locale.ROOT)),
                json.readValue(row.getString("validation_violations"), VIOLATIONS), instant(row, "validated_at"));
        return new Schedule(row.getObject("id", UUID.class), json.readValue(row.getString("department_ids"), IDS),
                row.getObject("period_start", LocalDate.class), row.getObject("period_end", LocalDate.class),
                Schedule.Status.valueOf(row.getString("status").toUpperCase(Locale.ROOT)), row.getInt("version"),
                instant(row, "published_at"), validation);
    }

    private Shift shift(ResultSet row, int number) throws SQLException {
        return new Shift(row.getObject("id", UUID.class), row.getObject("schedule_id", UUID.class),
                instant(row, "starts_at"), instant(row, "ends_at"), row.getObject("department_id", UUID.class),
                json.readValue(row.getString("slots"), SLOTS));
    }

    private static Assignment assignment(ResultSet row, int number) throws SQLException {
        return new Assignment(row.getObject("id", UUID.class), row.getObject("schedule_id", UUID.class),
                row.getObject("shift_id", UUID.class), row.getObject("position_id", UUID.class),
                row.getObject("employee_id", UUID.class), row.getBoolean("locked"));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        var value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant == null ? null : instant.atOffset(java.time.ZoneOffset.UTC);
    }
}
