package org.shiftify.schedule.validation;

import com.google.protobuf.Timestamp;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.grpc.Metadata;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;
import org.shiftify.rules.contracts.v1.Assignment;
import org.shiftify.rules.contracts.v1.RulesValidatorGrpc;
import org.shiftify.rules.contracts.v1.Shift;
import org.shiftify.rules.contracts.v1.Slot;
import org.shiftify.rules.contracts.v1.ValidateRequest;
import org.shiftify.schedule.schedule.application.ScheduleValidator;
import org.shiftify.schedule.schedule.application.ValidationSnapshot;
import org.shiftify.schedule.schedule.domain.Violation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Calls rules' Validate (contract copied in src/main/proto) with the caller's token and a deadline. Circuit breaker
 * and bulkhead: {@code resilience4j.*.instances.rules}. Every failure surfaces as an exception, which the service
 * turns into an unknown validation.
 */
@Component
class RulesClient implements ScheduleValidator {
    static final String RULES = "rules";
    private static final Metadata.Key<String> AUTHORIZATION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    private final RulesValidatorGrpc.RulesValidatorBlockingStub stub;
    private final Duration deadline;

    RulesClient(RulesValidatorGrpc.RulesValidatorBlockingStub stub,
                @Value("${schedule.validation.timeout:PT5S}") Duration deadline) {
        this.stub = stub;
        this.deadline = deadline;
    }

    @Override
    @CircuitBreaker(name = RULES)
    @Bulkhead(name = RULES)
    public List<Violation> validate(ValidationSnapshot snapshot, String accessToken) {
        var headers = new Metadata();
        headers.put(AUTHORIZATION, "Bearer " + accessToken);
        try {
            return stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers))
                    .withDeadlineAfter(deadline.toMillis(), TimeUnit.MILLISECONDS)
                    .validate(request(snapshot))
                    .getViolationsList().stream()
                    .map(violation -> new Violation(violation.getRuleId(), violation.getRuleType(), violation.getHard(),
                            violation.getEmployeeId(), violation.getShiftId(), violation.getMessage()))
                    .toList();
        } catch (StatusRuntimeException failed) {
            throw new RulesUnavailable(failed);
        }
    }

    static ValidateRequest request(ValidationSnapshot snapshot) {
        var request = ValidateRequest.newBuilder()
                .setScheduleId(snapshot.scheduleId().toString())
                .setTimeZone(snapshot.zone().getId());
        for (var shift : snapshot.shifts()) {
            var proto = Shift.newBuilder()
                    .setShiftId(shift.id().toString())
                    .setStartsAt(timestamp(shift.start()))
                    .setEndsAt(timestamp(shift.end()));
            if (shift.departmentId() != null) {
                proto.setDepartmentId(shift.departmentId().toString());
            }
            shift.slots().forEach(slot -> proto.addSlots(Slot.newBuilder()
                    .setPositionId(slot.positionId().toString()).setCount(slot.count())));
            request.addShifts(proto);
        }
        snapshot.assignments().forEach(assignment -> request.addAssignments(Assignment.newBuilder()
                .setEmployeeId(assignment.employeeId().toString())
                .setShiftId(assignment.shiftId().toString())
                .setPositionId(assignment.positionId().toString())));
        return request.build();
    }

    private static Timestamp timestamp(Instant instant) {
        return Timestamp.newBuilder().setSeconds(instant.getEpochSecond()).setNanos(instant.getNano()).build();
    }

    /** rules answered with an error status or not at all. */
    static class RulesUnavailable extends RuntimeException {
        RulesUnavailable(StatusRuntimeException cause) {
            super("rules answered " + cause.getStatus().getCode(), cause);
        }
    }
}
