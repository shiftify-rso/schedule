# schedule

Company schedule drafts, shifts and employee assignments.

Part of [Shiftify](https://github.com/shiftify-rso/shiftify). See the [general spec](https://github.com/shiftify-rso/shiftify/blob/main/docs/SPEC.md).

| | |
|---|---|
| Tier | scheduling-generic |
| Owns | Schedule, Shift, ShiftTemplate, Assignment, OverrideLog |
| Spec | [SPEC.md](SPEC.md) |

## First slice

The service has a Java 25/Spring Boot API, PostgreSQL schema with tenant RLS, and draft/shift/assignment endpoints. Every assignment change sends the full schedule snapshot to the `rules` gRPC validator and returns/stores the current validation result. Schedule scope is company-wide by default; optional department IDs are retained for later. Employee availability stays in the `availability` service. Publishing remains disabled while the full legal checks and override audit are incomplete.

If the validator or availability service is unreachable, the response reports `validation_status: unavailable`; it never claims the draft is valid. Publishing returns 503. Contracts are in [OpenAPI](contracts/openapi.yaml); detailed boundaries and follow-up work are in [SPEC.md](SPEC.md).

## Run

Needs Java 25 and a PostgreSQL `schedule` database with the migration applied. From this folder:

```sh
./gradlew bootRun
```

For kind, from `../infra`: `make up PROFILE=all SERVICES=schedule`.

The API is at `http://localhost/api/schedule/v1/schedules`. Requests use the caller's `org_id` claim and `admin`/`manager` roles for edits; employees can read published schedules only. Availability overlay, publishing, event outbox, department-level authorization and work-hour views are pending.

## Configuration

| Parameter | Purpose | Default |
|---|---|---|
| `SCHEDULE_DB_URL` | Schedule PostgreSQL URL | `jdbc:postgresql://localhost:5432/schedule` |
| `SCHEDULE_DB_USER` | Database owner | `schedule` |
| `SCHEDULE_DB_PASSWORD` | Database password | empty |
| `SCHEDULE_JWT_ISSUER_URI` | Expected Keycloak issuer | `http://localhost/auth/realms/shiftify-dev` |
| `SCHEDULE_JWT_JWK_SET_URI` | Keycloak signing keys | local dev realm JWKS URL |
| `SCHEDULE_VALIDATION_TIMEOUT` | Deadline for a rules validation call | `PT5S` |

## License

[Apache-2.0](LICENSE)
