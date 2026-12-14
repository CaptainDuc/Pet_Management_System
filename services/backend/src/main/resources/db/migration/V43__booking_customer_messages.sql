CREATE TABLE booking_customer_messages (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    booking_id uuid NOT NULL REFERENCES bookings(id) ON DELETE CASCADE,
    message text NOT NULL CHECK (length(btrim(message)) BETWEEN 1 AND 2000),
    sent_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    read_at timestamptz
);

CREATE INDEX booking_customer_messages_thread ON booking_customer_messages (booking_id, id DESC);
CREATE INDEX booking_customer_messages_unread ON booking_customer_messages (booking_id, id DESC) WHERE read_at IS NULL;
