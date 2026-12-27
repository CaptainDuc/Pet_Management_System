ALTER TABLE invoices ADD COLUMN issued_by UUID REFERENCES users(id),
                     ADD COLUMN idempotency_key VARCHAR(128);
CREATE UNIQUE INDEX uq_invoice_issue_request ON invoices(issued_by, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
