ALTER TABLE orders ADD COLUMN product_order_id uuid,
    ADD CONSTRAINT separate_product_payment CHECK (
        product_order_id IS NULL OR (booking_id IS NULL AND invoice_id IS NULL)
    );
CREATE UNIQUE INDEX orders_open_product ON orders(product_order_id)
    WHERE product_order_id IS NOT NULL AND status IN ('PENDING','PARTIALLY_PAID','PAID');
