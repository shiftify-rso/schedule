package org.shiftify.schedule;

import org.shiftify.schedule.schedule.application.ScheduleValidator;
import org.shiftify.schedule.schedule.application.ValidationSnapshot;
import org.shiftify.schedule.schedule.domain.Violation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs schedule against PostgreSQL in a container as the non-superuser owner, so row-level security applies as on
 * services-db. A bearer token is "role.orgId"; rules is a fake that records what it was asked.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(ScheduleServiceTest.TestBeans.class)
public abstract class ScheduleServiceTest {
    protected static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:18-alpine")
            .withDatabaseName("schedule")
            .withInitScript("test-database.sql");

    static {
        DATABASE.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", () -> "schedule");
        properties.add("spring.datasource.password", () -> "schedule");
    }

    @LocalServerPort
    protected int port;
    @Autowired
    protected JsonMapper json;
    @Autowired
    protected FakeRules rules;

    protected final HttpClient http = HttpClient.newHttpClient();
    protected final UUID org = UUID.randomUUID();

    protected static String token(String role, UUID org) {
        return role + "." + org;
    }

    protected HttpResponse<String> send(String method, String path, String token, Object body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    protected JsonNode body(HttpResponse<String> response) {
        return json.readTree(response.body());
    }

    /** rules as a fake: answers {@code violations}, or fails while {@code down}. */
    public static class FakeRules implements ScheduleValidator {
        public final List<ValidationSnapshot> asked = new CopyOnWriteArrayList<>();
        public final AtomicBoolean down = new AtomicBoolean();
        public volatile List<Violation> violations = List.of();

        @Override
        public List<Violation> validate(ValidationSnapshot snapshot, String accessToken) {
            asked.add(snapshot);
            if (down.get()) {
                throw new IllegalStateException("rules is down");
            }
            return violations;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestBeans {
        @Bean
        JwtDecoder testJwtDecoder() {
            return token -> {
                var parts = token.split("\\.", -1);
                if (parts.length < 2) {
                    throw new BadJwtException("not a test token");
                }
                var claims = Jwt.withTokenValue(token).header("alg", "RS256").subject("schedule-test")
                        .claim("realm_access", Map.of("roles", List.of(parts[0])));
                if (!parts[1].isEmpty()) {
                    claims.claim("org_id", parts[1]);
                }
                return claims.build();
            };
        }

        @Bean
        @Primary
        FakeRules fakeRules() {
            return new FakeRules();
        }
    }
}
