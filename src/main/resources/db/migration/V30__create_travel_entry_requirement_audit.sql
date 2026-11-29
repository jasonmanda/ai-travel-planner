-- Verification timestamp is only populated when an administrator verifies a rule.
ALTER TABLE travel_entry_requirements
    ALTER COLUMN verified_at DROP NOT NULL;

-- Auditable history for administrative changes to travel entry requirements.
CREATE TABLE travel_entry_requirement_audit (
    id BIGSERIAL PRIMARY KEY,
    requirement_id BIGINT NOT NULL,
    action VARCHAR(30) NOT NULL,
    actor VARCHAR(180) NOT NULL,
    reason VARCHAR(1000),
    before_snapshot JSONB,
    after_snapshot JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_travel_entry_audit_action CHECK (action IN ('CREATED', 'UPDATED', 'VERIFIED', 'REJECTED'))
);

CREATE INDEX idx_travel_entry_audit_requirement
    ON travel_entry_requirement_audit(requirement_id, created_at DESC);
