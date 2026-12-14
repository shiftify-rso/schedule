package org.shiftify.schedule.schedule.api;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.oauth2.jwt.Jwt;
import java.util.UUID;

final class Caller {
    private Caller() {}
    static UUID organization(Jwt jwt) {
        Object value = jwt.getClaims().get("org_id");
        if (value instanceof String text) try { return UUID.fromString(text); } catch (IllegalArgumentException ignored) { }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A UUID org_id claim is required.");
    }
    static UUID employee(Jwt jwt) {
        Object value = jwt.getClaims().get("employee_id");
        if (value instanceof String text) try { return UUID.fromString(text); } catch (IllegalArgumentException ignored) { }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An employee_id claim is required.");
    }
    static boolean manager(Jwt jwt) {
        Object value = jwt.getClaims().get("realm_access");
        return value instanceof java.util.Map<?, ?> access && access.get("roles") instanceof java.util.Collection<?> roles
                && (roles.contains("admin") || roles.contains("manager"));
    }
}
