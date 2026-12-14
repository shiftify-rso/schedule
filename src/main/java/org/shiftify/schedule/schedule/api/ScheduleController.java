package org.shiftify.schedule.schedule.api;

import io.grpc.StatusRuntimeException;
import org.shiftify.schedule.validation.RulesValidationClient;
import org.shiftify.rules.contracts.v1.ValidateRequest;
import org.shiftify.rules.contracts.v1.ValidateResponse;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/v1/schedules")
class ScheduleController {
    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final RulesValidationClient rules;

    ScheduleController(JdbcClient jdbc, JsonMapper json, RulesValidationClient rules) {
        this.jdbc = jdbc; this.json = json; this.rules = rules;
    }

    @GetMapping
    @Transactional(readOnly = true)
    List<ScheduleView> list(@AuthenticationPrincipal Jwt token) {
        UUID orgId = Caller.organization(token);
        setOrganization(orgId);
        String statusFilter = Caller.manager(token) ? "status in ('draft','published')" : "status = 'published'";
        return jdbc.sql("select id,department_ids::text as department_ids,period_start,period_end,status,version,published_at,validation_status,validation_violations::text as validation_violations,can_publish,validated_at from schedules where " + statusFilter + " order by period_start desc,id")
                .query((rs, row) -> scheduleView(rs.getObject("id", UUID.class), rs.getString("department_ids"),
                        rs.getObject("period_start", LocalDate.class), rs.getObject("period_end", LocalDate.class),
                        rs.getString("status"), rs.getInt("version"), rs.getObject("published_at", OffsetDateTime.class),
                        rs.getString("validation_status"), rs.getString("validation_violations"), rs.getBoolean("can_publish"),
                        rs.getObject("validated_at", OffsetDateTime.class))).list();
    }

    @PostMapping
    @Transactional
    ResponseEntity<ScheduleView> create(@AuthenticationPrincipal Jwt token, @RequestBody CreateSchedule request) {
        requireManager(token);
        UUID orgId = Caller.organization(token);
        setOrganization(orgId);
        if (request.periodStart() == null || request.periodEnd() == null || request.periodEnd().isBefore(request.periodStart())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A schedule needs a valid inclusive date period.");
        }
        List<UUID> departments = request.departmentIds() == null ? List.of() : request.departmentIds();
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into schedules (org_id,id,department_ids,period_start,period_end) values (:org,:id,cast(:departments as jsonb),:start,:end)")
                .param("org", orgId).param("id", id).param("departments", json.writeValueAsString(departments))
                .param("start", request.periodStart()).param("end", request.periodEnd()).update();
        validateCurrent(orgId, id, token);
        ScheduleView view = find(orgId, id);
        return ResponseEntity.status(HttpStatus.CREATED).eTag(etag(view.version())).body(view);
    }

    @GetMapping("/{scheduleId}")
    @Transactional(readOnly = true)
    ResponseEntity<ScheduleView> get(@PathVariable UUID scheduleId, @AuthenticationPrincipal Jwt token) {
        UUID orgId = Caller.organization(token);
        setOrganization(orgId);
        ScheduleView view = findVisible(orgId, scheduleId, token);
        return ResponseEntity.ok().eTag(etag(view.version())).body(view);
    }

    @PostMapping("/{scheduleId}/shifts")
    @Transactional
    ResponseEntity<ShiftView> addShift(@PathVariable UUID scheduleId, @AuthenticationPrincipal Jwt token,
                                       @RequestBody ShiftRequest request) {
        requireManager(token);
        UUID orgId = Caller.organization(token);
        setOrganization(orgId);
        ScheduleView schedule = find(orgId, scheduleId);
        requireDraft(schedule);
        if (request.startsAt() == null || request.endsAt() == null || !request.startsAt().isBefore(request.endsAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Shift end must be after its start.");
        }
        if (request.startsAt().toLocalDate().isBefore(schedule.periodStart())
                || request.startsAt().toLocalDate().isAfter(schedule.periodEnd())
                || request.endsAt().toLocalDate().isAfter(schedule.periodEnd().plusDays(1))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Shift must fit within the schedule period.");
        }
        if (request.slots() == null || request.slots().isEmpty()
                || request.slots().stream().anyMatch(slot -> slot == null || slot.positionId() == null || slot.count() < 1)
                || request.slots().stream().map(Slot::positionId).distinct().count() != request.slots().size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A shift needs unique position slots with positive counts.");
        }
        UUID shiftId = UUID.randomUUID();
        jdbc.sql("insert into shifts (org_id,id,schedule_id,starts_at,ends_at,slots) values (:org,:id,:schedule,:start,:end,cast(:slots as jsonb))")
                .param("org", orgId).param("id", shiftId).param("schedule", scheduleId)
                .param("start", request.startsAt()).param("end", request.endsAt())
                .param("slots", json.writeValueAsString(request.slots())).update();
        bumpVersion(orgId, scheduleId);
        validateCurrent(orgId, scheduleId, token);
        return ResponseEntity.status(HttpStatus.CREATED).body(findShift(orgId, shiftId));
    }

    @GetMapping("/{scheduleId}/shifts")
    @Transactional(readOnly = true)
    List<ShiftView> shifts(@PathVariable UUID scheduleId, @AuthenticationPrincipal Jwt token) {
        UUID orgId = Caller.organization(token);
        setOrganization(orgId);
        findVisible(orgId, scheduleId, token);
        return jdbc.sql("select id from shifts where org_id=:org and schedule_id=:schedule order by starts_at,id")
                .param("org", orgId).param("schedule", scheduleId).query((rs, row) -> rs.getObject("id", UUID.class))
                .list().stream().map(id -> findShift(orgId, id)).toList();
    }

    @PostMapping("/{scheduleId}/shifts/{shiftId}/assignments")
    @Transactional
    ResponseEntity<AssignmentChangeResult> assign(@PathVariable UUID scheduleId, @PathVariable UUID shiftId,
                                                  @AuthenticationPrincipal Jwt token, @RequestBody AssignmentRequest request) {
        requireManager(token);
        UUID orgId = Caller.organization(token);
        setOrganization(orgId);
        requireDraft(find(orgId, scheduleId));
        jdbc.sql("select id from shifts where org_id=:org and schedule_id=:schedule and id=:shift for update")
                .param("org", orgId).param("schedule", scheduleId).param("shift", shiftId).query(UUID.class).single();
        ShiftView shift = findShift(orgId, shiftId);
        if (request.positionId() == null || request.employeeId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Position and employee are required.");
        }
        Slot slot = shift.slots().stream().filter(s -> s.positionId().equals(request.positionId())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "The position is not a slot on this shift."));
        long assigned = jdbc.sql("select count(*) from assignments where org_id=:org and shift_id=:shift and position_id=:position")
                .param("org", orgId).param("shift", shiftId).param("position", request.positionId()).query(Long.class).single();
        if (assigned >= slot.count()) throw new ResponseStatusException(HttpStatus.CONFLICT, "All slots for this position are assigned.");
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("insert into assignments (org_id,id,schedule_id,shift_id,position_id,employee_id) values (:org,:id,:schedule,:shift,:position,:employee)")
                    .param("org", orgId).param("id", id).param("schedule", scheduleId).param("shift", shiftId)
                    .param("position", request.positionId()).param("employee", request.employeeId()).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This employee is already assigned to the shift.");
        }
        bumpVersion(orgId, scheduleId);
        AssignmentView assignment = new AssignmentView(id, scheduleId, shiftId, request.positionId(), request.employeeId(), false);
        return ResponseEntity.status(HttpStatus.CREATED).body(new AssignmentChangeResult(assignment, validateCurrent(orgId, scheduleId, token)));
    }

    @GetMapping("/{scheduleId}/assignments")
    @Transactional(readOnly = true)
    List<AssignmentView> assignments(@PathVariable UUID scheduleId, @AuthenticationPrincipal Jwt token) {
        UUID orgId = Caller.organization(token);
        setOrganization(orgId);
        findVisible(orgId, scheduleId, token);
        return jdbc.sql("select id,schedule_id,shift_id,position_id,employee_id,locked from assignments where org_id=:org and schedule_id=:schedule order by shift_id,position_id,employee_id")
                .param("org", orgId).param("schedule", scheduleId)
                .query((rs, row) -> new AssignmentView(rs.getObject("id", UUID.class), rs.getObject("schedule_id", UUID.class),
                        rs.getObject("shift_id", UUID.class), rs.getObject("position_id", UUID.class),
                        rs.getObject("employee_id", UUID.class), rs.getBoolean("locked"))).list();
    }

    @DeleteMapping("/{scheduleId}/assignments/{assignmentId}")
    @Transactional
    ResponseEntity<AssignmentChangeResult> unassign(@PathVariable UUID scheduleId, @PathVariable UUID assignmentId,
                                                     @AuthenticationPrincipal Jwt token) {
        requireManager(token);
        UUID orgId = Caller.organization(token);
        setOrganization(orgId);
        requireDraft(find(orgId, scheduleId));
        AssignmentView removed = jdbc.sql("delete from assignments where org_id=:org and schedule_id=:schedule and id=:id returning id,schedule_id,shift_id,position_id,employee_id,locked")
                .param("org", orgId).param("schedule", scheduleId).param("id", assignmentId)
                .query((rs, row) -> new AssignmentView(rs.getObject("id", UUID.class), rs.getObject("schedule_id", UUID.class),
                        rs.getObject("shift_id", UUID.class), rs.getObject("position_id", UUID.class),
                        rs.getObject("employee_id", UUID.class), rs.getBoolean("locked"))).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        bumpVersion(orgId, scheduleId);
        return ResponseEntity.ok(new AssignmentChangeResult(removed, validateCurrent(orgId, scheduleId, token)));
    }

    @PostMapping("/{scheduleId}/publish")
    @Transactional(readOnly = true)
    void publishUnavailable(@PathVariable UUID scheduleId, @AuthenticationPrincipal Jwt token) {
        requireManager(token);
        UUID orgId = Caller.organization(token);
        setOrganization(orgId);
        find(orgId, scheduleId);
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Publishing remains disabled until the full legal validation and override workflow is implemented.");
    }

    private ValidationResult validateCurrent(UUID orgId, UUID scheduleId, Jwt token) {
        try {
            ValidateRequest.Builder request = ValidateRequest.newBuilder().setOrganizationId(orgId.toString()).setScheduleId(scheduleId.toString());
            List<ShiftView> shifts = jdbc.sql("select id from shifts where org_id=:org and schedule_id=:schedule order by starts_at,id")
                    .param("org", orgId).param("schedule", scheduleId).query((rs, row) -> rs.getObject("id", UUID.class))
                    .list().stream().map(id -> findShift(orgId, id)).toList();
            for (ShiftView shift : shifts) {
                OffsetDateTime start = shift.startsAt(), end = shift.endsAt();
                request.addShifts(org.shiftify.rules.contracts.v1.Shift.newBuilder().setShiftId(shift.id().toString())
                        .setStartsAtEpochSecond(start.toInstant().getEpochSecond()).setStartsAtNano(start.toInstant().getNano())
                        .setEndsAtEpochSecond(end.toInstant().getEpochSecond()).setEndsAtNano(end.toInstant().getNano())
                        .setLocalDate(start.toLocalDate().toString()).setLocalDayOfWeek(start.getDayOfWeek().getValue())
                        .setLocalStartMinute(start.getHour() * 60 + start.getMinute())
                        .setLocalEndDate(end.toLocalDate().toString())
                        .setLocalEndMinute(end.getHour() * 60 + end.getMinute() + ((end.getSecond() > 0 || end.getNano() > 0) ? 1 : 0)));
            }
            jdbc.sql("select employee_id,shift_id from assignments where org_id=:org and schedule_id=:schedule order by employee_id,shift_id")
                    .param("org", orgId).param("schedule", scheduleId)
                    .query((rs, row) -> request.addAssignments(org.shiftify.rules.contracts.v1.Assignment.newBuilder()
                            .setEmployeeId(rs.getObject("employee_id", UUID.class).toString())
                            .setShiftId(rs.getObject("shift_id", UUID.class).toString()).build())).list();
            ValidateResponse response = rules.validate(request.build(), token.getTokenValue());
            List<ValidationIssue> issues = response.getViolationsList().stream().map(v -> new ValidationIssue(v.getRuleId(), v.getHard(),
                    v.getEmployeeId(), v.getShiftId(), v.getMessage(), v.getSource())).toList();
            String status = issues.isEmpty() ? "valid" : "violations";
            persistValidation(orgId, scheduleId, status, issues, response.getCanPublish());
            return new ValidationResult(status, response.getCanPublish(), issues, OffsetDateTime.now());
        } catch (StatusRuntimeException unavailable) {
            if (unavailable.getStatus().getCode() != io.grpc.Status.Code.UNAVAILABLE
                    && unavailable.getStatus().getCode() != io.grpc.Status.Code.DEADLINE_EXCEEDED) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Rules rejected the validation request.", unavailable);
            }
            markUnavailable(orgId, scheduleId);
            return new ValidationResult("unavailable", false, List.of(), null);
        }
    }

    private void persistValidation(UUID orgId, UUID scheduleId, String status, List<ValidationIssue> issues, boolean canPublish) {
        jdbc.sql("update schedules set validation_status=:status,validation_violations=cast(:violations as jsonb),can_publish=:can,validated_at=now() where org_id=:org and id=:id")
                .param("status", status).param("violations", json.writeValueAsString(issues)).param("can", canPublish)
                .param("org", orgId).param("id", scheduleId).update();
    }

    private void markUnavailable(UUID orgId, UUID scheduleId) {
        jdbc.sql("update schedules set validation_status='unavailable',validation_violations='[]'::jsonb,can_publish=false,validated_at=null where org_id=:org and id=:id")
                .param("org", orgId).param("id", scheduleId).update();
    }

    private ScheduleView findVisible(UUID orgId, UUID id, Jwt token) {
        ScheduleView view = find(orgId, id);
        if (!Caller.manager(token) && !"published".equals(view.status())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return view;
    }
    private ScheduleView find(UUID orgId, UUID id) {
        return jdbc.sql("select id,department_ids::text as department_ids,period_start,period_end,status,version,published_at,validation_status,validation_violations::text as validation_violations,can_publish,validated_at from schedules where org_id=:org and id=:id")
                .param("org", orgId).param("id", id).query((rs, row) -> scheduleView(rs.getObject("id", UUID.class),
                        rs.getString("department_ids"), rs.getObject("period_start", LocalDate.class), rs.getObject("period_end", LocalDate.class),
                        rs.getString("status"), rs.getInt("version"), rs.getObject("published_at", OffsetDateTime.class),
                        rs.getString("validation_status"), rs.getString("validation_violations"), rs.getBoolean("can_publish"),
                        rs.getObject("validated_at", OffsetDateTime.class))).single();
    }
    private ShiftView findShift(UUID orgId, UUID id) {
        return jdbc.sql("select id,schedule_id,starts_at,ends_at,slots::text as slots from shifts where org_id=:org and id=:id")
                .param("org", orgId).param("id", id).query((rs, row) -> new ShiftView(rs.getObject("id", UUID.class),
                        rs.getObject("schedule_id", UUID.class), rs.getObject("starts_at", OffsetDateTime.class),
                        rs.getObject("ends_at", OffsetDateTime.class), json.readValue(rs.getString("slots"), json.getTypeFactory().constructCollectionType(List.class, Slot.class)))).single();
    }
    private ScheduleView scheduleView(UUID id, String departments, LocalDate start, LocalDate end, String status, int version,
                                     OffsetDateTime publishedAt, String validationStatus, String violations, boolean canPublish,
                                     OffsetDateTime validatedAt) {
        return new ScheduleView(id, json.readValue(departments, json.getTypeFactory().constructCollectionType(List.class, UUID.class)),
                start, end, status, version, publishedAt, validationStatus, canPublish,
                json.readValue(violations, json.getTypeFactory().constructCollectionType(List.class, ValidationIssue.class)), validatedAt);
    }
    private void setOrganization(UUID orgId) {
        jdbc.sql("select set_config('app.org_id', :org, true)").param("org", orgId.toString()).query(String.class).single();
    }
    private void bumpVersion(UUID orgId, UUID scheduleId) {
        jdbc.sql("update schedules set version=version+1,updated_at=now() where org_id=:org and id=:id")
                .param("org", orgId).param("id", scheduleId).update();
    }
    private static void requireManager(Jwt token) {
        if (!Caller.manager(token)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
    private static void requireDraft(ScheduleView view) {
        if (!"draft".equals(view.status())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Published schedules cannot be edited in this initial version.");
    }
    @ExceptionHandler(DataAccessResourceFailureException.class)
    ResponseEntity<ProblemDetail> databaseUnavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "Schedule storage is unavailable."));
    }
    @ExceptionHandler(EmptyResultDataAccessException.class)
    ResponseEntity<ProblemDetail> missingResource() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ProblemDetail.forStatus(HttpStatus.NOT_FOUND));
    }
    private static String etag(int version) { return "\"" + version + "\""; }

    record CreateSchedule(LocalDate periodStart, LocalDate periodEnd, List<UUID> departmentIds) {}
    record ShiftRequest(OffsetDateTime startsAt, OffsetDateTime endsAt, List<Slot> slots) {}
    record Slot(UUID positionId, int count) {}
    record AssignmentRequest(UUID positionId, UUID employeeId) {}
    record ScheduleView(UUID id, List<UUID> departmentIds, LocalDate periodStart, LocalDate periodEnd, String status,
                        int version, OffsetDateTime publishedAt, String validationStatus, boolean canPublish,
                        List<ValidationIssue> validationViolations, OffsetDateTime validatedAt) {}
    record ShiftView(UUID id, UUID scheduleId, OffsetDateTime startsAt, OffsetDateTime endsAt, List<Slot> slots) {}
    record AssignmentView(UUID id, UUID scheduleId, UUID shiftId, UUID positionId, UUID employeeId, boolean locked) {}
    record AssignmentChangeResult(AssignmentView assignment, ValidationResult validation) {}
    record ValidationResult(String status, boolean canPublish, List<ValidationIssue> violations, OffsetDateTime validatedAt) {}
    record ValidationIssue(String ruleId, boolean hard, String employeeId, String shiftId, String message, String source) {}
}
