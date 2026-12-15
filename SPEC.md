# `schedule` — Service Spec

## Purpose
- **Tier:** scheduling-generic (general SPEC §10)
- **Responsibility:** schedule drafts, shifts, assignments, locks and publishing. Employees give availability in `availability`; managers build the schedule here.

## Resolved open decisions
| ID | Choice | Why |
|---|---|---|
| O-db (schedule) | PostgreSQL database `schedule` on `services-db`, `org_id` on every row, forced RLS; only `schedule` may connect (`REVOKE CONNECT … FROM PUBLIC`) | General SPEC database baseline |
| O-scope | A schedule covers an inclusive date period (≤63 days); empty `department_ids` = whole organization. A shift's `department_id` is optional until staff serves departments; without one, rules applies only global rules | Departments aren't served yet; the model already supports them |
| O-api (schedule) | REST `/v1/schedules` with draft, shift and assignment resources; publish is an intent endpoint. Errors: problem+json with `code` and `field` | General SPEC §12 |
| O-validate | Every edit is committed first; rules `Validate` then runs on the committed version outside any transaction (circuit breaker + bulkhead `rules`, 5 s deadline), and the result is stored in a second transaction only if the version is unchanged. Any rules failure leaves validation `unavailable`; the edit stays | A slow or broken rules never holds DB connections or locks, never undoes an edit (SPEC §15) |
| O-version | `version` counts every change (draft edits too) and is the ETag; publish will bump it too | One counter is enough for optimistic concurrency and publishing |
| O-zone | One zone from config (`SCHEDULE_TIME_ZONE`, `Europe/Ljubljana`) for periods, days and weeks; the client's offset only identifies the instant. Later the organization's `time_zone` from staff | Staff doesn't serve organizations yet |
| O-publish | `POST /publish` answers 501 until the override log and outbox exist | Publishing with unresolved violations would break general SPEC §4 |

## Owned data
- `Schedule`: `id`, `department_ids`, `period_start`, `period_end`, `status` (`draft`/`published`), `version`, `published_at`, latest validation (`validation_status`, `validation_violations`, `validated_at`), timestamps.
- `Shift`: `id`, `schedule_id`, `starts_at`, `ends_at` (instants; ≤24 h, may cross midnight; starts within the period), optional `department_id`, `slots` (`position_id`, `count`).
- `Assignment`: `id`, `schedule_id`, `shift_id`, `position_id`, `employee_id`, `locked`. One per employee per shift; at most `count` per slot.
- `OverrideLog`: schedule id and version, manager id, accepted violations (written by publish, later).
- No cross-service foreign keys. Every transaction sets `app.org_id`; tables use `ENABLE` + `FORCE ROW LEVEL SECURITY`.

## API
- Contract: [`contracts/openapi.yaml`](contracts/openapi.yaml).
- Managers and admins: create and read drafts, add shifts, assign and unassign. Employees: read published schedules only; drafts answer 404.
- Every edit answers the changed resource, the new `version` and that version's `validation`. A new or unassigned schedule is `valid` without asking rules.
- `validation.can_publish`: no hard violation and validation not `unavailable`.
- rules contract: copied from rules into `src/main/proto/rules.proto` (rules owns it).

## Events
| Direction | Event | Schema (Apicurio ID) | Notes |
|---|---|---|---|
| produces | `schedule.published` | `schedule.schedule.published.v1` (future) | Outbox + Debezium |
| produces | `schedule.changed` | `schedule.schedule.changed.v1` (future) | Published changes, with affected employee ids |

## Dependencies
| Needs | From | Mechanism | Protocol |
|---|---|---|---|
| Storage | `services-db`, database `schedule` | Transaction | JDBC |
| Validation | `rules` | `Validate` with the caller's JWT after each edit | gRPC |
| Employees, positions, departments | `staff` | Later: membership and skill checks | REST or replica |

## Failure behaviour
- Database down: answers 503 (`STORAGE_UNAVAILABLE`); readiness is false.
- rules down, slow, or refusing: the edit is kept and validation is `unavailable`; after half of 10+ recent calls fail, the circuit opens for 10 s and edits skip rules entirely.

## Config & secrets
- `SCHEDULE_DB_URL`, `SCHEDULE_DB_USER`, `SCHEDULE_DB_PASSWORD` (generated in the cluster).
- `SCHEDULE_JWT_ISSUER_URI`, `SCHEDULE_JWT_JWK_SET_URI`.
- `SCHEDULE_RULES_GRPC_TARGET` (`static://rules:9090`), `SCHEDULE_VALIDATION_TIMEOUT` (`PT5S`), `SCHEDULE_TIME_ZONE` (`Europe/Ljubljana`).

## Follow-ups
- Publish with OverrideLog and outbox; editing published schedules.
- `If-Match` on edits and `Idempotency-Key` on creates (general SPEC §12).
- Shift edit and delete, locks, shift templates; staff membership checks.
