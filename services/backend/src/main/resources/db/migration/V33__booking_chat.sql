CREATE TABLE booking_chat_sessions (
    id UUID PRIMARY KEY,
    customer_id UUID NOT NULL REFERENCES users(id),
    revision BIGINT NOT NULL DEFAULT 0,
    state TEXT NOT NULL DEFAULT '{}',
    last_request_id VARCHAR(80),
    last_response TEXT,
    confirmed_booking_id UUID REFERENCES bookings(id),
    expires_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_booking_chat_customer ON booking_chat_sessions(customer_id, expires_at);
