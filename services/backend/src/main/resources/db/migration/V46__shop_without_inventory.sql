-- Older clients still read the stock flag. Keep existing listings buyable
-- without changing the owner's decision to stop selling a product or variant.
UPDATE product_variants v
SET is_available = true
FROM products p
WHERE p.id = v.product_id AND p.is_active AND v.is_active AND NOT v.is_available;
