-- Preserve every receipt. Conflicting historical payments must be reconciled
-- before the migration can proceed, never silently removed or marked unpaid.
CREATE UNIQUE INDEX orders_open_booking ON orders(booking_id)
    WHERE booking_id IS NOT NULL AND status IN ('PENDING','PARTIALLY_PAID','PAID');
CREATE UNIQUE INDEX orders_open_invoice ON orders(invoice_id)
    WHERE invoice_id IS NOT NULL AND status IN ('PENDING','PARTIALLY_PAID','PAID');
