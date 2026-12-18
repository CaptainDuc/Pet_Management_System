-- Composite keys keep both the pet and the optional chat in the customer's scope.
ALTER TABLE pets ADD CONSTRAINT uq_pets_owner_id UNIQUE (owner_id, id);

ALTER TABLE booking_chat_sessions
    ADD COLUMN initial_request_id VARCHAR(80),
    ADD COLUMN last_request_hash BYTEA,
    ADD CONSTRAINT ck_chat_initial_request CHECK (btrim(initial_request_id) <> ''),
    ADD CONSTRAINT ck_chat_request_hash CHECK (octet_length(last_request_hash) = 32),
    ADD CONSTRAINT uq_chat_customer_id UNIQUE (customer_id, id);

CREATE UNIQUE INDEX uq_chat_initial_request
    ON booking_chat_sessions (customer_id, initial_request_id) WHERE initial_request_id IS NOT NULL;

-- Canonical set for checking array contents and comparing plans independently of order.
-- Catalogue eligibility is checked at generation.
CREATE FUNCTION recommendation_service_set(ids UUID[]) RETURNS UUID[]
LANGUAGE SQL IMMUTABLE STRICT AS $$
    SELECT ARRAY(SELECT DISTINCT service_id FROM unnest(ids) AS s(service_id)
                 WHERE service_id IS NOT NULL ORDER BY service_id)
$$;

CREATE TABLE recommendation_requests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id UUID NOT NULL REFERENCES users(id),
    pet_id UUID NOT NULL,
    conversation_id UUID,
    request_key VARCHAR(100) NOT NULL CHECK (btrim(request_key) <> ''),
    call_no SMALLINT NOT NULL DEFAULT 0 CHECK (call_no >= 0),
    request_hash BYTEA NOT NULL CHECK (octet_length(request_hash) = 32),
    source VARCHAR(20) NOT NULL CHECK (source IN ('DIRECT', 'CHAT_RULE', 'CHAT_AGENT')),
    model_version VARCHAR(32) NOT NULL,
    ranking_mode VARCHAR(24) NOT NULL,
    priority VARCHAR(24) CHECK (priority IN ('LOW_PRICE', 'SHORT_DURATION', 'FAMILIAR_SERVICE')),
    service_ids UUID[] NOT NULL CHECK (array_ndims(service_ids) = 1 AND cardinality(service_ids) BETWEEN 1 AND 6
        AND cardinality(service_ids) = cardinality(recommendation_service_set(service_ids))),
    budget NUMERIC(15,2) CHECK (budget BETWEEN 0 AND 1000000000),
    max_duration_minutes SMALLINT NOT NULL DEFAULT 210 CHECK (max_duration_minutes BETWEEN 15 AND 210),
    baseline_price NUMERIC(15,2) NOT NULL CHECK (baseline_price >= 0 AND baseline_price < 'Infinity'::NUMERIC),
    baseline_duration SMALLINT NOT NULL CHECK (baseline_duration > 0),
    candidate_count INTEGER NOT NULL CHECK (candidate_count >= 0),
    min_price NUMERIC(15,2),
    min_duration SMALLINT,
    w_price NUMERIC NOT NULL,
    w_duration NUMERIC NOT NULL,
    w_history NUMERIC NOT NULL,
    profile_revision BIGINT NOT NULL DEFAULT 0 CHECK (profile_revision >= 0),
    engine_snapshot JSONB NOT NULL CHECK (jsonb_typeof(engine_snapshot) = 'object'),
    message TEXT NOT NULL,
    generated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_rec_pet FOREIGN KEY (customer_id, pet_id) REFERENCES pets(owner_id, id),
    CONSTRAINT fk_rec_chat FOREIGN KEY (customer_id, conversation_id)
        REFERENCES booking_chat_sessions(customer_id, id) ON DELETE SET NULL (conversation_id),
    CONSTRAINT uq_rec_retry UNIQUE (customer_id, request_key, call_no),
    CONSTRAINT uq_rec_scope UNIQUE (id, customer_id, pet_id),
    CONSTRAINT ck_rec_mode CHECK (
        (model_version = 'knowledge-based-v1' AND ranking_mode IN
            ('COLD_START', 'FEATURE_DISABLED', 'MIXED_V1', 'INVALID_PROFILE'))
        OR (model_version = 'adaptive-v2' AND ranking_mode IN ('ADAPTIVE', 'EXPLICIT_PRIORITY')
            AND (ranking_mode <> 'EXPLICIT_PRIORITY' OR priority IS NOT NULL))
    ),
    CONSTRAINT ck_rec_minima CHECK (
        (candidate_count = 0 AND min_price IS NULL AND min_duration IS NULL)
        OR (candidate_count > 0 AND min_price IS NOT NULL AND min_duration IS NOT NULL
            AND min_price >= 0 AND min_price < 'Infinity'::NUMERIC
            AND (budget IS NULL OR min_price <= budget) AND min_duration BETWEEN 1 AND max_duration_minutes)
    ),
    CONSTRAINT ck_rec_weights CHECK (
        w_price BETWEEN 0 AND 1 AND w_duration BETWEEN 0 AND 1 AND w_history BETWEEN 0 AND 1
        AND abs(w_price + w_duration + w_history - 1) <= 1e-9
    )
);

CREATE INDEX idx_rec_history ON recommendation_requests (customer_id, pet_id, generated_at DESC);
CREATE INDEX idx_rec_model ON recommendation_requests (model_version, generated_at DESC);
CREATE INDEX idx_rec_chat ON recommendation_requests (conversation_id) WHERE conversation_id IS NOT NULL;

CREATE TABLE recommendation_options (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recommendation_id UUID NOT NULL REFERENCES recommendation_requests(id),
    plan_id UUID NOT NULL,
    service_ids UUID[] NOT NULL CHECK (array_ndims(service_ids) = 1 AND cardinality(service_ids) BETWEEN 1 AND 6
        AND cardinality(service_ids) = cardinality(recommendation_service_set(service_ids))),
    items_snapshot JSONB NOT NULL,
    generated_rank SMALLINT NOT NULL CHECK (generated_rank BETWEEN 1 AND 3),
    offered_rank SMALLINT CHECK (offered_rank BETWEEN 1 AND 3),
    total_price NUMERIC(15,2) NOT NULL CHECK (total_price >= 0 AND total_price < 'Infinity'::NUMERIC),
    duration_minutes SMALLINT NOT NULL CHECK (duration_minutes BETWEEN 1 AND 210),
    savings NUMERIC(15,2) NOT NULL CHECK (savings >= 0 AND savings < 'Infinity'::NUMERIC),
    feature_price NUMERIC NOT NULL CHECK (feature_price BETWEEN 0 AND 1),
    feature_duration NUMERIC NOT NULL CHECK (feature_duration BETWEEN 0 AND 1),
    feature_history NUMERIC NOT NULL CHECK (feature_history BETWEEN 0 AND 1),
    raw_score NUMERIC NOT NULL CHECK (raw_score BETWEEN 0 AND 1),
    score NUMERIC(6,2) NOT NULL CHECK (score BETWEEN 0 AND 100),
    component_scores JSONB NOT NULL CHECK (jsonb_typeof(component_scores) = 'object'),
    reasons TEXT[] NOT NULL,
    extra_services TEXT[] NOT NULL DEFAULT '{}',
    displayed_at TIMESTAMPTZ,
    selected_at TIMESTAMPTZ,
    CONSTRAINT uq_rec_generated_rank UNIQUE (recommendation_id, generated_rank),
    CONSTRAINT uq_rec_offered_rank UNIQUE (recommendation_id, offered_rank),
    CONSTRAINT uq_rec_plan UNIQUE (recommendation_id, plan_id),
    CONSTRAINT uq_rec_option UNIQUE (recommendation_id, id),
    CONSTRAINT ck_rec_items CHECK (CASE WHEN jsonb_typeof(items_snapshot) = 'array'
        THEN jsonb_array_length(items_snapshot) = cardinality(service_ids)
            AND NOT jsonb_path_exists(items_snapshot, '$[*] ? (@.type() != "object")')
        ELSE FALSE END),
    CONSTRAINT ck_rec_reasons CHECK (CASE WHEN array_ndims(reasons) = 1
        THEN array_position(reasons, NULL) IS NULL ELSE FALSE END),
    CONSTRAINT ck_rec_extras CHECK (CASE WHEN array_ndims(extra_services) = 1
        THEN array_position(extra_services, NULL) IS NULL ELSE cardinality(extra_services) = 0 END),
    CONSTRAINT ck_rec_offered CHECK (offered_rank IS NOT NULL OR (displayed_at IS NULL AND selected_at IS NULL))
);

CREATE UNIQUE INDEX uq_rec_service_set
    ON recommendation_options (recommendation_id, recommendation_service_set(service_ids));

-- Older clients can select a plan without reporting a display event.
CREATE UNIQUE INDEX uq_rec_selected ON recommendation_options (recommendation_id) WHERE selected_at IS NOT NULL;

CREATE TABLE recommendation_preferences (
    customer_id UUID NOT NULL REFERENCES users(id),
    pet_id UUID NOT NULL,
    w_price NUMERIC NOT NULL DEFAULT (35::NUMERIC(36,34) / 60),
    w_duration NUMERIC NOT NULL DEFAULT (15::NUMERIC(36,34) / 60),
    w_history NUMERIC NOT NULL DEFAULT (10::NUMERIC(36,34) / 60),
    feedback_count BIGINT NOT NULL DEFAULT 0 CHECK (feedback_count >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (customer_id, pet_id),
    CONSTRAINT fk_pref_pet FOREIGN KEY (customer_id, pet_id) REFERENCES pets(owner_id, id),
    CONSTRAINT ck_pref_weights CHECK (
        w_price BETWEEN 0 AND 1 AND w_duration BETWEEN 0 AND 1 AND w_history BETWEEN 0 AND 1
        AND abs(w_price + w_duration + w_history - 1) <= 1e-9
    )
);

CREATE TABLE recommendation_feedback (
    recommendation_id UUID PRIMARY KEY,
    option_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    pet_id UUID NOT NULL,
    reasons TEXT[] NOT NULL,
    alpha NUMERIC NOT NULL DEFAULT 0.1 CHECK (alpha > 0 AND alpha <= 1),
    before_price NUMERIC NOT NULL,
    before_duration NUMERIC NOT NULL,
    before_history NUMERIC NOT NULL,
    after_price NUMERIC NOT NULL,
    after_duration NUMERIC NOT NULL,
    after_history NUMERIC NOT NULL,
    profile_revision BIGINT NOT NULL CHECK (profile_revision >= 1),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_feedback_request FOREIGN KEY (recommendation_id, customer_id, pet_id)
        REFERENCES recommendation_requests(id, customer_id, pet_id),
    CONSTRAINT fk_feedback_option FOREIGN KEY (recommendation_id, option_id)
        REFERENCES recommendation_options(recommendation_id, id),
    CONSTRAINT fk_feedback_profile FOREIGN KEY (customer_id, pet_id)
        REFERENCES recommendation_preferences(customer_id, pet_id),
    CONSTRAINT uq_feedback_revision UNIQUE (customer_id, pet_id, profile_revision),
    -- Canonical order also makes retries with equivalent reason sets comparable.
    CONSTRAINT ck_feedback_reasons CHECK (reasons IN (
        '{LOW_PRICE}', '{SHORT_DURATION}', '{FAMILIAR_SERVICE}',
        '{LOW_PRICE,SHORT_DURATION}', '{LOW_PRICE,FAMILIAR_SERVICE}', '{SHORT_DURATION,FAMILIAR_SERVICE}',
        '{LOW_PRICE,SHORT_DURATION,FAMILIAR_SERVICE}'
    )),
    CONSTRAINT ck_feedback_before CHECK (
        before_price BETWEEN 0 AND 1 AND before_duration BETWEEN 0 AND 1 AND before_history BETWEEN 0 AND 1
        AND abs(before_price + before_duration + before_history - 1) <= 1e-9
    ),
    CONSTRAINT ck_feedback_after CHECK (
        after_price BETWEEN 0 AND 1 AND after_duration BETWEEN 0 AND 1 AND after_history BETWEEN 0 AND 1
        AND abs(after_price + after_duration + after_history - 1) <= 1e-9
    )
);

CREATE INDEX idx_feedback_history ON recommendation_feedback (customer_id, pet_id, created_at DESC);
