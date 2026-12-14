# `schedule` — Service Spec

## Purpose
- **Tier:** scheduling-generic (general SPEC §10)
- **Responsibility:** Own company schedule drafts, shifts, assignments, locks and publishing; support department scope when the department workflow is ready.
- **First slice:** company-wide drafts with a date period. Employees submit recurring availability/preferences through `availability`; managers use those submissions to build and approve the schedule. Schedule does not own availability or employee work-hour metrics.

## Resolved open decisions
| ID | Choice | Why |
|---|---|---|
| O-db (schedule) | PostgreSQL database `schedule` on `services-db`, with tenant-owned rows carrying `org_id` and forced RLS | Matches the general SPEC database baseline |
| O-scope (first slice) | Schedule drafts may cover the whole organization; `department_ids` is an empty/optional scope in the API and persisted as a list, ready for departments later | Department workflows are not ready, but the general model already supports multi-department schedules |
| O-flow (first slice) | Employees express when they can/prefer to work in `availability`; managers create shifts and assign employees in `schedule` | Matches the user's workflow and keeps availability in its existing owner service |
| O-api (schedule) | REST `/v1/schedules` API with draft, shift and assignment resources; publish is a separate intent endpoint | Follows general SPEC §12 and allows later UI integration |
| O-publish (first slice) | Do not enable publishing until the rules validation contract is agreed and implemented | Publishing with unresolved violations would violate general SPEC §4 |
| O-stats (first slice) | Work-hour totals are derived from schedule assignments; a metrics UI is deferred | Avoids duplicating employee/availability data and leaves the UI follow-up straightforward |

## Owned data
- `Schedule`: `id`, `org_id`, `department_ids` (empty for organization-wide first slice), `period_start`, `period_end`, `status` (`draft`/`published`), `version`, `published_at`, timestamps.
- `Shift`: `id`, `org_id`, `schedule_id`, `start`, `end`, `slots` (position id and count); timestamps. Shift timestamps are instants; duration must be positive and may cross midnight.
- The validation snapshot includes local start and end dates/times, as well as UTC instants, so weekly availability works for overnight shifts.
- `Assignment`: `id`, `org_id`, `schedule_id`, `shift_id`, `position_id`, `employee_id`, `locked`, timestamps.
- `OverrideLog`: schedule id/version, manager id, and violations accepted during explicit publish override.
- No cross-service foreign keys. Employee, position and department ids are references resolved by their owning services. Every table uses forced RLS on `org_id`.

## API
- Contract: [`contracts/openapi.yaml`](contracts/openapi.yaml).
- Implemented manager endpoints: create/read schedules, add/read shifts, add/remove assignments. Shift update/delete and assignment update/lock endpoints are pending.
- Employee endpoints: read published schedules only. Drafts are never visible to employees.
- Publish: `POST /v1/schedules/{id}/publish`; requires rule validation and explicit override when violations exist, recording `OverrideLog`.
- Schedule creation and reads return an ETag based on the schedule version. `If-Match` handling and idempotent create replay remain to be completed before the API is considered production-ready. Errors use RFC 9457 problem+json.
- Every proposed assignment change calls `rules` Validate with the complete affected schedule snapshot. A failed validation call leaves status unavailable; publishing remains disabled.

## Events
| Direction | Event | Schema (Apicurio ID) | Notes |
|---|---|---|---|
| produces | `schedule.published` | `schedule.schedule.published.v1` (future contract) | Notify employees and update downstream readers; outbox + Debezium |
| produces | `schedule.changed` | `schedule.schedule.changed.v1` (future contract) | Published schedule updates include affected employee ids |

## Tasks (RabbitMQ)
None in the first slice.

## Dependencies
| Needs | From | Mechanism | Protocol |
|---|---|---|---|
| Schedule storage | `services-db`, database `schedule` | Transaction | JDBC |
| Employee availability/preferences | `availability` | Later manager view integration | REST or event-built replica; select during implementation based on established patterns |
| Employee/position directory and department membership | `staff` | Later validation/read integration | REST or event-built replica; select during implementation based on established patterns |
| Assignment validation | `rules` | Required before publish and live validation | gRPC |

## Failure behaviour
- Database unavailable: schedule writes fail with 503; readiness is false.
- Rules or availability unavailable: validation state is unavailable and publishing is blocked; do not treat it as a clean schedule.
- Availability unavailable: draft data remains readable/editable; availability overlay is marked unavailable and must not be presented as complete.

## Config & secrets
- `SCHEDULE_DB_URL`, `SCHEDULE_DB_USER`, `SCHEDULE_DB_PASSWORD`.
- `SCHEDULE_JWT_ISSUER_URI`, `SCHEDULE_JWT_JWK_SET_URI`.
- DB credentials are generated in the cluster; no secrets are committed.

## Acceptance tests
- General SPEC §15, Schedule editing: manager creates a draft for a period, edits shifts/assignments, validation reports violations; employees cannot read drafts; published schedule can be read by employees.
- Service-level checks: tenant isolation/RLS, manager versus employee visibility, positive shift duration including cross-midnight shifts, organization-wide scope with empty department list, assignment capacity and duplicate employee prevention.
- Tests requiring rules validation/publish must wait until the gRPC request contract and evaluator are implemented. Idempotency keys, `If-Match` enforcement, availability overlays, staff membership checks, publishing, event outbox, and editing published schedules are follow-up work.

- Add shift templates, edit/delete shifts, and allow changes to published schedules with versioning after the draft flow is complete.
