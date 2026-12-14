package org.shiftify.schedule.schedule.api;

import org.jspecify.annotations.Nullable;
import org.shiftify.schedule.schedule.domain.ScheduleProblem;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** RFC 9457 problem+json with a {@code code} and, when one input is at fault, its {@code field}. */
@RestControllerAdvice
class ApiErrors {

    @ExceptionHandler(ScheduleProblem.class)
    ResponseEntity<ProblemDetail> refused(ScheduleProblem problem) {
        var status = switch (problem.kind()) {
            case INVALID -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
        };
        return answer(status, problem.field(), problem.code(), problem.getMessage());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> malformed() {
        return answer(HttpStatus.BAD_REQUEST, null, "MALFORMED_REQUEST", "The request is not valid JSON of the expected shape.");
    }

    @ExceptionHandler(ScheduleController.PublishNotImplemented.class)
    ResponseEntity<ProblemDetail> publish(RuntimeException error) {
        return answer(HttpStatus.NOT_IMPLEMENTED, null, "PUBLISH_NOT_IMPLEMENTED", error.getMessage());
    }

    @ExceptionHandler({DataAccessResourceFailureException.class, CannotCreateTransactionException.class})
    ResponseEntity<ProblemDetail> storage() {
        return answer(HttpStatus.SERVICE_UNAVAILABLE, null, "STORAGE_UNAVAILABLE", "Schedule storage is unavailable.");
    }

    private static ResponseEntity<ProblemDetail> answer(HttpStatus status, @Nullable String field, String code, String detail) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        if (field != null) {
            problem.setProperty("field", field);
        }
        return ResponseEntity.status(status).body(problem);
    }
}
