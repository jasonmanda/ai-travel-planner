-- Travel formalities are nationality-specific and destination-specific.
-- No sample visa rules are inserted: absence of verified data must never imply visa exemption.
CREATE TABLE travel_entry_requirements (
    id BIGSERIAL PRIMARY KEY,
    nationality_iso_code CHAR(2) NOT NULL,
    destination_iso_code CHAR(2) NOT NULL,
    visa_requirement VARCHAR(40) NOT NULL DEFAULT 'UNKNOWN',
    maximum_stay_days INTEGER,
    passport_validity_months INTEGER,
    passport_blank_pages INTEGER,
    vaccination_requirements TEXT,
    health_requirements TEXT,
    additional_requirements TEXT,
    source_name VARCHAR(180) NOT NULL,
    source_url VARCHAR(1000) NOT NULL,
    verified_at TIMESTAMPTZ NOT NULL,
    valid_until DATE,
    data_status VARCHAR(20) NOT NULL DEFAULT 'VERIFIED',
    verification_notes VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_travel_entry_pair UNIQUE (nationality_iso_code, destination_iso_code),
    CONSTRAINT ck_travel_entry_visa CHECK (visa_requirement IN (
        'VISA_REQUIRED', 'VISA_ON_ARRIVAL', 'E_VISA', 'VISA_FREE', 'TRANSIT_ONLY', 'UNKNOWN'
    )),
    CONSTRAINT ck_travel_entry_stay CHECK (maximum_stay_days IS NULL OR maximum_stay_days > 0),
    CONSTRAINT ck_travel_entry_passport CHECK (passport_validity_months IS NULL OR passport_validity_months >= 0),
    CONSTRAINT ck_travel_entry_pages CHECK (passport_blank_pages IS NULL OR passport_blank_pages >= 0),
    CONSTRAINT ck_travel_entry_status CHECK (data_status IN ('VERIFIED', 'REVIEW_REQUIRED', 'REJECTED'))
);

CREATE INDEX idx_travel_entry_destination ON travel_entry_requirements(destination_iso_code);
CREATE INDEX idx_travel_entry_nationality ON travel_entry_requirements(nationality_iso_code);
