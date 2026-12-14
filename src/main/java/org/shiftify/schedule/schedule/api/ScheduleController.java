package org.shiftify.schedule.schedule.api;

import org.shiftify.schedule.schedule.application.ScheduleService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Reads: every role (employees see published schedules only). Writes: admins and managers (see ScheduleSecurity). */
@RestController
@RequestMapping("/v1/schedules")
class ScheduleController {
    private final ScheduleService schedules;

    ScheduleController(ScheduleService schedules) {
        this.schedules = schedules;
    }

    @GetMapping
    List<Views.ScheduleView> list(@AuthenticationPrincipal Jwt token) {
        return schedules.list(Caller.organization(token), Caller.manager(token)).stream()
                .map(schedule -> Views.ScheduleView.of(schedule, schedules.zone())).toList();
    }

    @PostMapping
    ResponseEntity<Views.ScheduleView> create(@AuthenticationPrincipal Jwt token,
                                              @RequestBody Views.CreateSchedule request) {
        var schedule = schedules.create(Caller.organization(token), request.periodStart(), request.periodEnd(),
                request.departmentIds());
        return ResponseEntity.status(HttpStatus.CREATED).eTag(etag(schedule.version()))
                .body(Views.ScheduleView.of(schedule, schedules.zone()));
    }

    @GetMapping("/{scheduleId}")
    ResponseEntity<Views.ScheduleView> get(@AuthenticationPrincipal Jwt token, @PathVariable UUID scheduleId) {
        var schedule = schedules.get(Caller.organization(token), scheduleId, Caller.manager(token));
        return ResponseEntity.ok().eTag(etag(schedule.version())).body(Views.ScheduleView.of(schedule, schedules.zone()));
    }

    @GetMapping("/{scheduleId}/shifts")
    List<Views.ShiftView> shifts(@AuthenticationPrincipal Jwt token, @PathVariable UUID scheduleId) {
        return schedules.shifts(Caller.organization(token), scheduleId, Caller.manager(token)).stream()
                .map(shift -> Views.ShiftView.of(shift, schedules.zone())).toList();
    }

    @PostMapping("/{scheduleId}/shifts")
    ResponseEntity<Views.ShiftChange> addShift(@AuthenticationPrincipal Jwt token, @PathVariable UUID scheduleId,
                                               @RequestBody Views.CreateShift request) {
        var edited = schedules.addShift(Caller.organization(token), scheduleId, token.getTokenValue(),
                instant(request.startsAt()), instant(request.endsAt()), request.departmentId(), request.slots());
        return ResponseEntity.status(HttpStatus.CREATED).eTag(etag(edited.version())).body(new Views.ShiftChange(
                Views.ShiftView.of(edited.value(), schedules.zone()), edited.version(),
                Views.ValidationView.of(edited.validation(), schedules.zone())));
    }

    @GetMapping("/{scheduleId}/assignments")
    List<Views.AssignmentView> assignments(@AuthenticationPrincipal Jwt token, @PathVariable UUID scheduleId) {
        return schedules.assignments(Caller.organization(token), scheduleId, Caller.manager(token)).stream()
                .map(Views.AssignmentView::of).toList();
    }

    @PostMapping("/{scheduleId}/shifts/{shiftId}/assignments")
    ResponseEntity<Views.AssignmentChange> assign(@AuthenticationPrincipal Jwt token, @PathVariable UUID scheduleId,
                                                  @PathVariable UUID shiftId,
                                                  @RequestBody Views.CreateAssignment request) {
        var edited = schedules.assign(Caller.organization(token), scheduleId, shiftId, token.getTokenValue(),
                request.positionId(), request.employeeId());
        return ResponseEntity.status(HttpStatus.CREATED).eTag(etag(edited.version())).body(change(edited));
    }

    @DeleteMapping("/{scheduleId}/assignments/{assignmentId}")
    ResponseEntity<Views.AssignmentChange> unassign(@AuthenticationPrincipal Jwt token, @PathVariable UUID scheduleId,
                                                    @PathVariable UUID assignmentId) {
        var edited = schedules.unassign(Caller.organization(token), scheduleId, assignmentId, token.getTokenValue());
        return ResponseEntity.ok().eTag(etag(edited.version())).body(change(edited));
    }

    /** Publishing needs the override log and outbox (SPEC follow-up); until then it answers 501. */
    @PostMapping("/{scheduleId}/publish")
    void publish(@AuthenticationPrincipal Jwt token, @PathVariable UUID scheduleId) {
        schedules.get(Caller.organization(token), scheduleId, true);
        throw new PublishNotImplemented();
    }

    private Views.AssignmentChange change(org.shiftify.schedule.schedule.application.Edited<
            org.shiftify.schedule.schedule.domain.Assignment> edited) {
        return new Views.AssignmentChange(Views.AssignmentView.of(edited.value()), edited.version(),
                Views.ValidationView.of(edited.validation(), schedules.zone()));
    }

    private static java.time.Instant instant(OffsetDateTime time) {
        return time == null ? null : time.toInstant();
    }

    private static String etag(int version) {
        return "\"" + version + "\"";
    }

    static final class PublishNotImplemented extends RuntimeException {
        PublishNotImplemented() {
            super("Publishing is not implemented yet.");
        }
    }

}
