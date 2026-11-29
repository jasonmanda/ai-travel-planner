-- Track source authority and auditable, non-destructive bulk imports.
CREATE TABLE travel_formalities_import_batches (
    id BIGSERIAL PRIMARY KEY,
    source_label VARCHAR(180) NOT NULL,
    imported_by VARCHAR(180) NOT NULL,
    total_rows INTEGER NOT NULL CHECK (total_rows >= 0),
    inserted_rows INTEGER NOT NULL DEFAULT 0 CHECK (inserted_rows >= 0),
    duplicate_rows INTEGER NOT NULL DEFAULT 0 CHECK (duplicate_rows >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE travel_entry_requirements
    ADD COLUMN source_authority_level VARCHAR(30) NOT NULL DEFAULT 'OTHER',
    ADD COLUMN import_batch_id BIGINT REFERENCES travel_formalities_import_batches(id);

ALTER TABLE travel_entry_requirements
    ADD CONSTRAINT ck_travel_entry_source_authority CHECK (
        source_authority_level IN ('OFFICIAL_GOVERNMENT', 'GOVERNMENT_TRAVEL_ADVICE', 'IATA_REFERENCE', 'OTHER')
    );

ALTER TABLE travel_entry_requirement_audit
    DROP CONSTRAINT ck_travel_entry_audit_action;

ALTER TABLE travel_entry_requirement_audit
    ADD CONSTRAINT ck_travel_entry_audit_action CHECK (
        action IN ('CREATED', 'UPDATED', 'VERIFIED', 'REJECTED', 'IMPORTED')
    );

CREATE INDEX idx_travel_entry_source_authority
    ON travel_entry_requirements(source_authority_level, data_status);

CREATE INDEX idx_travel_formalities_import_created
    ON travel_formalities_import_batches(created_at DESC);
