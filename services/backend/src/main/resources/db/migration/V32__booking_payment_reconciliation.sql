ALTER TABLE bookings DROP CONSTRAINT ck_bookings_payment_status;
ALTER TABLE bookings ADD CONSTRAINT ck_bookings_payment_status
    CHECK (payment_status IN ('UNPAID', 'PARTIALLY_PAID', 'PAID', 'REFUNDED'));

-- Cumulative bank receipts make duplicate and out-of-order callbacks harmless.
-- Refunds below record money returned outside the application, never initiate a transfer.
CREATE TABLE booking_payment_receipts (
    reference VARCHAR(80) PRIMARY KEY,
    booking_id UUID NOT NULL REFERENCES bookings(id),
    received_amount NUMERIC(15,2) NOT NULL CHECK (received_amount >= 0),
    refunded_amount NUMERIC(15,2) NOT NULL DEFAULT 0 CHECK (refunded_amount >= 0),
    review_amount NUMERIC(15,2) NOT NULL DEFAULT 0 CHECK (review_amount >= 0),
    reason VARCHAR(40),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (refunded_amount + review_amount <= received_amount)
);
CREATE INDEX idx_payment_receipts_booking ON booking_payment_receipts(booking_id);
CREATE TABLE booking_payment_refunds (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    reference VARCHAR(80) NOT NULL REFERENCES booking_payment_receipts(reference),
    amount NUMERIC(15,2) NOT NULL CHECK (amount > 0),
    refund_reference VARCHAR(120) NOT NULL,
    note VARCHAR(1000) NOT NULL,
    resolved_by UUID NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO booking_payment_receipts(reference, booking_id, received_amount)
SELECT CASE WHEN payment_method = 'CASH' THEN 'CASH:' || id::text
            ELSE payment_order_code END, id, total_amount
FROM bookings WHERE payment_status = 'PAID'
AND (payment_method = 'CASH' OR payment_order_code IS NOT NULL);
UPDATE booking_payment_receipts r SET review_amount = received_amount, reason = 'CANCELLED_PAYMENT'
FROM bookings b WHERE b.id = r.booking_id AND b.status = 'CANCELLED';
