-- V34: store destination stay-cost components separately instead of relying only
-- on one opaque daily-budget figure. Component values are never seeded from guesses.
-- Route-dependent flights and nationality-dependent visa fees are intentionally
-- excluded from this city-level catalogue.

CREATE TABLE city_cost_components (
    id BIGSERIAL PRIMARY KEY,
    city_id BIGINT NOT NULL REFERENCES cities(id) ON DELETE RESTRICT,
    category VARCHAR(30) NOT NULL,
    amount NUMERIC(12,2),
    currency VARCHAR(3),
    pricing_basis VARCHAR(30) NOT NULL,
    data_status VARCHAR(20) NOT NULL,
    source_name VARCHAR(180),
    source_url VARCHAR(1000),
    verified_at TIMESTAMPTZ,
    notes VARCHAR(1000),
    updated_by VARCHAR(180) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_city_cost_component UNIQUE (city_id, category),
    CONSTRAINT ck_city_cost_component_category CHECK (
        category IN ('ACCOMMODATION', 'MEALS', 'LOCAL_TRANSPORT', 'ACTIVITIES', 'OTHER')
    ),
    CONSTRAINT ck_city_cost_component_basis CHECK (
        pricing_basis IN ('PER_PERSON_PER_DAY', 'PER_PERSON_PER_TRIP', 'PER_TRIP')
    ),
    CONSTRAINT ck_city_cost_component_status CHECK (
        data_status IN ('VERIFIED', 'INDICATIVE', 'UNKNOWN')
    ),
    CONSTRAINT ck_city_cost_component_amount CHECK (
        amount IS NULL OR amount >= 0
    ),
    CONSTRAINT ck_city_cost_component_currency CHECK (
        currency IS NULL OR currency ~ '^[A-Z]{3}$'
    ),
    CONSTRAINT ck_city_cost_component_source_url CHECK (
        source_url IS NULL OR source_url ~* '^https?://[^[:space:]]+$'
    ),
    CONSTRAINT ck_city_cost_component_status_metadata CHECK (
        (
            data_status = 'UNKNOWN'
            AND amount IS NULL
            AND currency IS NULL
            AND verified_at IS NULL
        )
        OR (
            data_status = 'INDICATIVE'
            AND amount IS NOT NULL
            AND currency IS NOT NULL
            AND verified_at IS NULL
        )
        OR (
            data_status = 'VERIFIED'
            AND amount IS NOT NULL
            AND currency IS NOT NULL
            AND verified_at IS NOT NULL
            AND source_name IS NOT NULL
            AND BTRIM(source_name) <> ''
            AND source_url IS NOT NULL
            AND source_url ~* '^https?://[^[:space:]]+$'
        )
    )
);

CREATE INDEX idx_city_cost_components_city
    ON city_cost_components(city_id, category);

CREATE TABLE city_cost_component_history (
    id BIGSERIAL PRIMARY KEY,
    city_id BIGINT NOT NULL REFERENCES cities(id) ON DELETE RESTRICT,
    category VARCHAR(30) NOT NULL,
    amount NUMERIC(12,2),
    currency VARCHAR(3),
    pricing_basis VARCHAR(30) NOT NULL,
    data_status VARCHAR(20) NOT NULL,
    source_name VARCHAR(180),
    source_url VARCHAR(1000),
    verified_at TIMESTAMPTZ,
    notes VARCHAR(1000),
    changed_by VARCHAR(180) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT ck_city_cost_history_category CHECK (
        category IN ('ACCOMMODATION', 'MEALS', 'LOCAL_TRANSPORT', 'ACTIVITIES', 'OTHER')
    ),
    CONSTRAINT ck_city_cost_history_basis CHECK (
        pricing_basis IN ('PER_PERSON_PER_DAY', 'PER_PERSON_PER_TRIP', 'PER_TRIP')
    ),
    CONSTRAINT ck_city_cost_history_status CHECK (
        data_status IN ('VERIFIED', 'INDICATIVE', 'UNKNOWN')
    ),
    CONSTRAINT ck_city_cost_history_snapshot CHECK (
        (
            data_status = 'UNKNOWN'
            AND amount IS NULL
            AND currency IS NULL
            AND verified_at IS NULL
        )
        OR (
            data_status = 'INDICATIVE'
            AND amount IS NOT NULL
            AND amount >= 0
            AND currency ~ '^[A-Z]{3}

CREATE INDEX idx_city_cost_component_history_city_date
    ON city_cost_component_history(city_id, created_at DESC);

CREATE FUNCTION prevent_city_cost_component_history_mutation() RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'City cost component history is append-only; insert a new event instead';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_city_cost_component_history_immutable
BEFORE UPDATE OR DELETE ON city_cost_component_history
FOR EACH ROW EXECUTE FUNCTION prevent_city_cost_component_history_mutation();

-- Keep the exact component data used by each generated recommendation even if
-- the destination catalogue is subsequently edited.
CREATE TABLE trip_recommendation_cost_components (
    id BIGSERIAL PRIMARY KEY,
    recommendation_id BIGINT NOT NULL REFERENCES trip_recommendations(id) ON DELETE CASCADE,
    category VARCHAR(30) NOT NULL,
    amount NUMERIC(12,2),
    currency VARCHAR(3),
    pricing_basis VARCHAR(30) NOT NULL,
    data_status VARCHAR(20) NOT NULL,
    estimated_trip_amount NUMERIC(14,2),
    source_name VARCHAR(180),
    source_url VARCHAR(1000),
    verified_at TIMESTAMPTZ,
    notes VARCHAR(1000),

    CONSTRAINT uk_recommendation_cost_component UNIQUE (recommendation_id, category),
    CONSTRAINT ck_recommendation_cost_category CHECK (
        category IN ('ACCOMMODATION', 'MEALS', 'LOCAL_TRANSPORT', 'ACTIVITIES', 'OTHER')
    ),
    CONSTRAINT ck_recommendation_cost_basis CHECK (
        pricing_basis IN ('PER_PERSON_PER_DAY', 'PER_PERSON_PER_TRIP', 'PER_TRIP')
    ),
    CONSTRAINT ck_recommendation_cost_status CHECK (
        data_status IN ('VERIFIED', 'INDICATIVE', 'UNKNOWN')
    ),
    CONSTRAINT ck_recommendation_cost_amount CHECK (
        amount IS NULL OR amount >= 0
    ),
    CONSTRAINT ck_recommendation_cost_currency CHECK (
        currency IS NULL OR currency ~ '^[A-Z]{3}

COMMENT ON TABLE city_cost_components IS
    'Current source-traceable destination stay-cost components. Missing data is not inferred.';
COMMENT ON TABLE city_cost_component_history IS
    'Append-only history of changes to destination cost components.';
COMMENT ON TABLE trip_recommendation_cost_components IS
    'Immutable-at-generation snapshot of the city cost components used by a recommendation.';
COMMENT ON COLUMN city_cost_components.pricing_basis IS
    'PER_PERSON_PER_DAY, PER_PERSON_PER_TRIP, or PER_TRIP; defines how the component scales.';

            AND verified_at IS NULL
        )
        OR (
            data_status = 'VERIFIED'
            AND amount IS NOT NULL
            AND amount >= 0
            AND currency ~ '^[A-Z]{3}

CREATE INDEX idx_city_cost_component_history_city_date
    ON city_cost_component_history(city_id, created_at DESC);

CREATE FUNCTION prevent_city_cost_component_history_mutation() RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'City cost component history is append-only; insert a new event instead';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_city_cost_component_history_immutable
BEFORE UPDATE OR DELETE ON city_cost_component_history
FOR EACH ROW EXECUTE FUNCTION prevent_city_cost_component_history_mutation();

-- Keep the exact component data used by each generated recommendation even if
-- the destination catalogue is subsequently edited.
CREATE TABLE trip_recommendation_cost_components (
    id BIGSERIAL PRIMARY KEY,
    recommendation_id BIGINT NOT NULL REFERENCES trip_recommendations(id) ON DELETE CASCADE,
    category VARCHAR(30) NOT NULL,
    amount NUMERIC(12,2),
    currency VARCHAR(3),
    pricing_basis VARCHAR(30) NOT NULL,
    data_status VARCHAR(20) NOT NULL,
    estimated_trip_amount NUMERIC(14,2),
    source_name VARCHAR(180),
    source_url VARCHAR(1000),
    verified_at TIMESTAMPTZ,
    notes VARCHAR(1000),

    CONSTRAINT uk_recommendation_cost_component UNIQUE (recommendation_id, category)
);

COMMENT ON TABLE city_cost_components IS
    'Current source-traceable destination stay-cost components. Missing data is not inferred.';
COMMENT ON TABLE city_cost_component_history IS
    'Append-only history of changes to destination cost components.';
COMMENT ON TABLE trip_recommendation_cost_components IS
    'Immutable-at-generation snapshot of the city cost components used by a recommendation.';
COMMENT ON COLUMN city_cost_components.pricing_basis IS
    'PER_PERSON_PER_DAY, PER_PERSON_PER_TRIP, or PER_TRIP; defines how the component scales.';

            AND verified_at IS NOT NULL
            AND source_name IS NOT NULL
            AND BTRIM(source_name) <> ''
            AND source_url IS NOT NULL
            AND source_url ~* '^https?://[^[:space:]]+

CREATE INDEX idx_city_cost_component_history_city_date
    ON city_cost_component_history(city_id, created_at DESC);

CREATE FUNCTION prevent_city_cost_component_history_mutation() RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'City cost component history is append-only; insert a new event instead';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_city_cost_component_history_immutable
BEFORE UPDATE OR DELETE ON city_cost_component_history
FOR EACH ROW EXECUTE FUNCTION prevent_city_cost_component_history_mutation();

-- Keep the exact component data used by each generated recommendation even if
-- the destination catalogue is subsequently edited.
CREATE TABLE trip_recommendation_cost_components (
    id BIGSERIAL PRIMARY KEY,
    recommendation_id BIGINT NOT NULL REFERENCES trip_recommendations(id) ON DELETE CASCADE,
    category VARCHAR(30) NOT NULL,
    amount NUMERIC(12,2),
    currency VARCHAR(3),
    pricing_basis VARCHAR(30) NOT NULL,
    data_status VARCHAR(20) NOT NULL,
    estimated_trip_amount NUMERIC(14,2),
    source_name VARCHAR(180),
    source_url VARCHAR(1000),
    verified_at TIMESTAMPTZ,
    notes VARCHAR(1000),

    CONSTRAINT uk_recommendation_cost_component UNIQUE (recommendation_id, category)
);

COMMENT ON TABLE city_cost_components IS
    'Current source-traceable destination stay-cost components. Missing data is not inferred.';
COMMENT ON TABLE city_cost_component_history IS
    'Append-only history of changes to destination cost components.';
COMMENT ON TABLE trip_recommendation_cost_components IS
    'Immutable-at-generation snapshot of the city cost components used by a recommendation.';
COMMENT ON COLUMN city_cost_components.pricing_basis IS
    'PER_PERSON_PER_DAY, PER_PERSON_PER_TRIP, or PER_TRIP; defines how the component scales.';

        )
    )
);

CREATE INDEX idx_city_cost_component_history_city_date
    ON city_cost_component_history(city_id, created_at DESC);

CREATE FUNCTION prevent_city_cost_component_history_mutation() RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'City cost component history is append-only; insert a new event instead';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_city_cost_component_history_immutable
BEFORE UPDATE OR DELETE ON city_cost_component_history
FOR EACH ROW EXECUTE FUNCTION prevent_city_cost_component_history_mutation();

-- Keep the exact component data used by each generated recommendation even if
-- the destination catalogue is subsequently edited.
CREATE TABLE trip_recommendation_cost_components (
    id BIGSERIAL PRIMARY KEY,
    recommendation_id BIGINT NOT NULL REFERENCES trip_recommendations(id) ON DELETE CASCADE,
    category VARCHAR(30) NOT NULL,
    amount NUMERIC(12,2),
    currency VARCHAR(3),
    pricing_basis VARCHAR(30) NOT NULL,
    data_status VARCHAR(20) NOT NULL,
    estimated_trip_amount NUMERIC(14,2),
    source_name VARCHAR(180),
    source_url VARCHAR(1000),
    verified_at TIMESTAMPTZ,
    notes VARCHAR(1000),

    CONSTRAINT uk_recommendation_cost_component UNIQUE (recommendation_id, category)
);

COMMENT ON TABLE city_cost_components IS
    'Current source-traceable destination stay-cost components. Missing data is not inferred.';
COMMENT ON TABLE city_cost_component_history IS
    'Append-only history of changes to destination cost components.';
COMMENT ON TABLE trip_recommendation_cost_components IS
    'Immutable-at-generation snapshot of the city cost components used by a recommendation.';
COMMENT ON COLUMN city_cost_components.pricing_basis IS
    'PER_PERSON_PER_DAY, PER_PERSON_PER_TRIP, or PER_TRIP; defines how the component scales.';

    )
);

COMMENT ON TABLE city_cost_components IS
    'Current source-traceable destination stay-cost components. Missing data is not inferred.';
COMMENT ON TABLE city_cost_component_history IS
    'Append-only history of changes to destination cost components.';
COMMENT ON TABLE trip_recommendation_cost_components IS
    'Immutable-at-generation snapshot of the city cost components used by a recommendation.';
COMMENT ON COLUMN city_cost_components.pricing_basis IS
    'PER_PERSON_PER_DAY, PER_PERSON_PER_TRIP, or PER_TRIP; defines how the component scales.';

            AND verified_at IS NULL
        )
        OR (
            data_status = 'VERIFIED'
            AND amount IS NOT NULL
            AND amount >= 0
            AND currency ~ '^[A-Z]{3}

CREATE INDEX idx_city_cost_component_history_city_date
    ON city_cost_component_history(city_id, created_at DESC);

CREATE FUNCTION prevent_city_cost_component_history_mutation() RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'City cost component history is append-only; insert a new event instead';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_city_cost_component_history_immutable
BEFORE UPDATE OR DELETE ON city_cost_component_history
FOR EACH ROW EXECUTE FUNCTION prevent_city_cost_component_history_mutation();

-- Keep the exact component data used by each generated recommendation even if
-- the destination catalogue is subsequently edited.
CREATE TABLE trip_recommendation_cost_components (
    id BIGSERIAL PRIMARY KEY,
    recommendation_id BIGINT NOT NULL REFERENCES trip_recommendations(id) ON DELETE CASCADE,
    category VARCHAR(30) NOT NULL,
    amount NUMERIC(12,2),
    currency VARCHAR(3),
    pricing_basis VARCHAR(30) NOT NULL,
    data_status VARCHAR(20) NOT NULL,
    estimated_trip_amount NUMERIC(14,2),
    source_name VARCHAR(180),
    source_url VARCHAR(1000),
    verified_at TIMESTAMPTZ,
    notes VARCHAR(1000),

    CONSTRAINT uk_recommendation_cost_component UNIQUE (recommendation_id, category)
);

COMMENT ON TABLE city_cost_components IS
    'Current source-traceable destination stay-cost components. Missing data is not inferred.';
COMMENT ON TABLE city_cost_component_history IS
    'Append-only history of changes to destination cost components.';
COMMENT ON TABLE trip_recommendation_cost_components IS
    'Immutable-at-generation snapshot of the city cost components used by a recommendation.';
COMMENT ON COLUMN city_cost_components.pricing_basis IS
    'PER_PERSON_PER_DAY, PER_PERSON_PER_TRIP, or PER_TRIP; defines how the component scales.';

            AND verified_at IS NOT NULL
            AND source_name IS NOT NULL
            AND BTRIM(source_name) <> ''
            AND source_url IS NOT NULL
            AND source_url ~* '^https?://[^[:space:]]+

CREATE INDEX idx_city_cost_component_history_city_date
    ON city_cost_component_history(city_id, created_at DESC);

CREATE FUNCTION prevent_city_cost_component_history_mutation() RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'City cost component history is append-only; insert a new event instead';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_city_cost_component_history_immutable
BEFORE UPDATE OR DELETE ON city_cost_component_history
FOR EACH ROW EXECUTE FUNCTION prevent_city_cost_component_history_mutation();

-- Keep the exact component data used by each generated recommendation even if
-- the destination catalogue is subsequently edited.
CREATE TABLE trip_recommendation_cost_components (
    id BIGSERIAL PRIMARY KEY,
    recommendation_id BIGINT NOT NULL REFERENCES trip_recommendations(id) ON DELETE CASCADE,
    category VARCHAR(30) NOT NULL,
    amount NUMERIC(12,2),
    currency VARCHAR(3),
    pricing_basis VARCHAR(30) NOT NULL,
    data_status VARCHAR(20) NOT NULL,
    estimated_trip_amount NUMERIC(14,2),
    source_name VARCHAR(180),
    source_url VARCHAR(1000),
    verified_at TIMESTAMPTZ,
    notes VARCHAR(1000),

    CONSTRAINT uk_recommendation_cost_component UNIQUE (recommendation_id, category)
);

COMMENT ON TABLE city_cost_components IS
    'Current source-traceable destination stay-cost components. Missing data is not inferred.';
COMMENT ON TABLE city_cost_component_history IS
    'Append-only history of changes to destination cost components.';
COMMENT ON TABLE trip_recommendation_cost_components IS
    'Immutable-at-generation snapshot of the city cost components used by a recommendation.';
COMMENT ON COLUMN city_cost_components.pricing_basis IS
    'PER_PERSON_PER_DAY, PER_PERSON_PER_TRIP, or PER_TRIP; defines how the component scales.';

        )
    )
);

CREATE INDEX idx_city_cost_component_history_city_date
    ON city_cost_component_history(city_id, created_at DESC);

CREATE FUNCTION prevent_city_cost_component_history_mutation() RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'City cost component history is append-only; insert a new event instead';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_city_cost_component_history_immutable
BEFORE UPDATE OR DELETE ON city_cost_component_history
FOR EACH ROW EXECUTE FUNCTION prevent_city_cost_component_history_mutation();

-- Keep the exact component data used by each generated recommendation even if
-- the destination catalogue is subsequently edited.
CREATE TABLE trip_recommendation_cost_components (
    id BIGSERIAL PRIMARY KEY,
    recommendation_id BIGINT NOT NULL REFERENCES trip_recommendations(id) ON DELETE CASCADE,
    category VARCHAR(30) NOT NULL,
    amount NUMERIC(12,2),
    currency VARCHAR(3),
    pricing_basis VARCHAR(30) NOT NULL,
    data_status VARCHAR(20) NOT NULL,
    estimated_trip_amount NUMERIC(14,2),
    source_name VARCHAR(180),
    source_url VARCHAR(1000),
    verified_at TIMESTAMPTZ,
    notes VARCHAR(1000),

    CONSTRAINT uk_recommendation_cost_component UNIQUE (recommendation_id, category)
);

COMMENT ON TABLE city_cost_components IS
    'Current source-traceable destination stay-cost components. Missing data is not inferred.';
COMMENT ON TABLE city_cost_component_history IS
    'Append-only history of changes to destination cost components.';
COMMENT ON TABLE trip_recommendation_cost_components IS
    'Immutable-at-generation snapshot of the city cost components used by a recommendation.';
COMMENT ON COLUMN city_cost_components.pricing_basis IS
    'PER_PERSON_PER_DAY, PER_PERSON_PER_TRIP, or PER_TRIP; defines how the component scales.';

CREATE FUNCTION prevent_trip_recommendation_cost_component_mutation() RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'Recommendation cost component snapshots are immutable';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_trip_recommendation_cost_component_immutable
BEFORE UPDATE OR DELETE ON trip_recommendation_cost_components
FOR EACH ROW EXECUTE FUNCTION prevent_trip_recommendation_cost_component_mutation();
