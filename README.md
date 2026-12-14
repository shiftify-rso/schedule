# schedule

Company schedule drafts, shifts and employee assignments.

Part of [Shiftify](https://github.com/shiftify-rso/shiftify). See the [general spec](https://github.com/shiftify-rso/shiftify/blob/main/docs/SPEC.md).

| | |
|---|---|
| Tier | scheduling-generic |
| Owns | Schedule, Shift, ShiftTemplate, Assignment, OverrideLog |
| Spec | [SPEC.md](SPEC.md) |

## Status

- Drafts for a date period, shifts (cross-midnight allowed) with position slots, and assignments with slot limits; employees see published schedules only.
- Every edit is committed, then validated by `rules` over gRPC outside the transaction (circuit breaker + bulkhead). If rules is down the edit stays and validation is `unavailable`, never `valid`.
- Publishing answers 501 until the override log and outbox exist. See [SPEC.md](SPEC.md).

## Run

Needs Java 25 and a PostgreSQL `schedule` database with the migration applied. From this folder:

```sh
./gradlew bootRun
./gradlew test    # Testcontainers (needs Docker); rules is faked
```

For kind, from `../infra`: `make up PROFILE=all SERVICES=schedule`.

The API is at `http://localhost/api/schedule/v1/schedules`. The organization comes from the token's `org_id`; edits need `admin` or `manager`.

## Configuration

| Parameter | Purpose | Default |
|---|---|---|
| `SCHEDULE_DB_URL` | Schedule PostgreSQL URL | `jdbc:postgresql://localhost:5432/schedule` |
| `SCHEDULE_DB_USER` | Database owner | `schedule` |
| `SCHEDULE_DB_PASSWORD` | Database password | empty |
| `SCHEDULE_JWT_ISSUER_URI` | Expected Keycloak issuer | `http://localhost/auth/realms/shiftify-dev` |
| `SCHEDULE_JWT_JWK_SET_URI` | Keycloak signing keys | local dev realm JWKS URL |
| `SCHEDULE_RULES_GRPC_TARGET` | rules gRPC address | `static://rules:9090` |
| `SCHEDULE_VALIDATION_TIMEOUT` | Deadline for a rules validation call | `PT5S` |
| `SCHEDULE_TIME_ZONE` | Organization zone for periods, days and weeks | `Europe/Ljubljana` |

## License

[Apache-2.0](LICENSE)
