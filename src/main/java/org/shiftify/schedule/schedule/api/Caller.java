package org.shiftify.schedule.schedule.api;

import org.shiftify.schedule.schedule.domain.ScheduleProblem;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** Who calls: the organization and roles come only from the access token (general SPEC §1). */
final class Caller {
    private Caller() {
    }

    static UUID organization(Jwt token) {
        if (token.getClaims().get("org_id") instanceof String value) {
            try {
                return UUID.fromString(value);
            } catch (IllegalArgumentException notAUuid) {
                // reported below
            }
        }
        throw new ScheduleProblem(ScheduleProblem.Kind.FORBIDDEN, "ORGANIZATION_REQUIRED", null,
                "The access token must carry the caller's organization as a uuid org_id claim.");
    }

    static boolean manager(Jwt token) {
        return token.getClaims().get("realm_access") instanceof Map<?, ?> realm
                && realm.get("roles") instanceof Collection<?> roles
                && (roles.contains("admin") || roles.contains("manager"));
    }
}
