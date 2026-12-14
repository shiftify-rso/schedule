CREATE TABLE schedules (
  org_id uuid NOT NULL,
  id uuid NOT NULL,
  department_ids jsonb NOT NULL DEFAULT '[]'::jsonb CHECK (jsonb_typeof(department_ids) = 'array'),
  period_start date NOT NULL,
  period_end date NOT NULL,
  status text NOT NULL DEFAULT 'draft' CHECK (status IN ('draft', 'published')),
  validation_status text NOT NULL DEFAULT 'unavailable' CHECK (validation_status IN ('unavailable','valid','violations')),
  validation_violations jsonb NOT NULL DEFAULT '[]'::jsonb CHECK (jsonb_typeof(validation_violations) = 'array'),
  can_publish boolean NOT NULL DEFAULT false,
  validated_at timestamptz,
  version integer NOT NULL DEFAULT 1 CHECK (version > 0),
  published_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (org_id, id),
  CHECK (period_start <= period_end),
  CHECK ((status = 'draft' AND published_at IS NULL) OR (status = 'published' AND published_at IS NOT NULL))
);
CREATE INDEX schedules_period ON schedules (org_id, period_start, period_end);
ALTER TABLE schedules ENABLE ROW LEVEL SECURITY;
ALTER TABLE schedules FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant ON schedules
  USING (org_id = nullif(current_setting('app.org_id', true), '')::uuid)
  WITH CHECK (org_id = nullif(current_setting('app.org_id', true), '')::uuid);

CREATE TABLE shifts (
  org_id uuid NOT NULL,
  id uuid NOT NULL,
  schedule_id uuid NOT NULL,
  starts_at timestamptz NOT NULL,
  ends_at timestamptz NOT NULL,
  slots jsonb NOT NULL CHECK (jsonb_typeof(slots) = 'array'),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (org_id, id),
  FOREIGN KEY (org_id, schedule_id) REFERENCES schedules (org_id, id) ON DELETE CASCADE,
  UNIQUE (org_id, schedule_id, id),
  CHECK (starts_at < ends_at)
);
CREATE INDEX shifts_schedule ON shifts (org_id, schedule_id, starts_at);
ALTER TABLE shifts ENABLE ROW LEVEL SECURITY;
ALTER TABLE shifts FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant ON shifts
  USING (org_id = nullif(current_setting('app.org_id', true), '')::uuid)
  WITH CHECK (org_id = nullif(current_setting('app.org_id', true), '')::uuid);

CREATE TABLE assignments (
  org_id uuid NOT NULL,
  id uuid NOT NULL,
  schedule_id uuid NOT NULL,
  shift_id uuid NOT NULL,
  position_id uuid NOT NULL,
  employee_id uuid NOT NULL,
  locked boolean NOT NULL DEFAULT false,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (org_id, id),
  FOREIGN KEY (org_id, schedule_id) REFERENCES schedules (org_id, id) ON DELETE CASCADE,
  FOREIGN KEY (org_id, schedule_id, shift_id) REFERENCES shifts (org_id, schedule_id, id) ON DELETE CASCADE,
  UNIQUE (org_id, shift_id, employee_id)
);
CREATE INDEX assignments_schedule_employee ON assignments (org_id, schedule_id, employee_id);
ALTER TABLE assignments ENABLE ROW LEVEL SECURITY;
ALTER TABLE assignments FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant ON assignments
  USING (org_id = nullif(current_setting('app.org_id', true), '')::uuid)
  WITH CHECK (org_id = nullif(current_setting('app.org_id', true), '')::uuid);

CREATE TABLE override_log (
  org_id uuid NOT NULL,
  id uuid NOT NULL,
  schedule_id uuid NOT NULL,
  version integer NOT NULL,
  manager_id uuid NOT NULL,
  violations jsonb NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (org_id, id),
  FOREIGN KEY (org_id, schedule_id) REFERENCES schedules (org_id, id) ON DELETE CASCADE
);
ALTER TABLE override_log ENABLE ROW LEVEL SECURITY;
ALTER TABLE override_log FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant ON override_log
  USING (org_id = nullif(current_setting('app.org_id', true), '')::uuid)
  WITH CHECK (org_id = nullif(current_setting('app.org_id', true), '')::uuid);
