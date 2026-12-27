-- One completed pair per account. No pet, chat, free-text answer or preference data.
CREATE TABLE recommendation_study (
    customer_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    protocol SMALLINT NOT NULL CHECK (protocol = 1),
    arm SMALLINT NOT NULL CHECK (arm BETWEEN 0 AND 3),
    price_choice SMALLINT NOT NULL CHECK (price_choice BETWEEN 0 AND 2),
    price_reason VARCHAR(12) NOT NULL CHECK (price_reason IN ('PRICE','TIME','HISTORY','UNSURE')),
    price_clarity SMALLINT NOT NULL CHECK (price_clarity BETWEEN 1 AND 5),
    price_satisfaction SMALLINT NOT NULL CHECK (price_satisfaction BETWEEN 1 AND 5),
    time_choice SMALLINT NOT NULL CHECK (time_choice BETWEEN 0 AND 2),
    time_reason VARCHAR(12) NOT NULL CHECK (time_reason IN ('PRICE','TIME','HISTORY','UNSURE')),
    time_clarity SMALLINT NOT NULL CHECK (time_clarity BETWEEN 1 AND 5),
    time_satisfaction SMALLINT NOT NULL CHECK (time_satisfaction BETWEEN 1 AND 5),
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
