-- ============================================================
-- Pet Care Platform — Flyway Migration V34
-- Remove multi-branch support (single-location clinic)
-- ============================================================

-- 1. Drop foreign key constraints referencing branches (only if table exists)
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name = 'staff') THEN
        ALTER TABLE staff DROP CONSTRAINT IF EXISTS staff_branch_id_fkey;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name = 'resources') THEN
        ALTER TABLE resources DROP CONSTRAINT IF EXISTS resources_branch_id_fkey;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name = 'bookings') THEN
        ALTER TABLE bookings DROP CONSTRAINT IF EXISTS bookings_branch_id_fkey;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name = 'inventory_items') THEN
        ALTER TABLE inventory_items DROP CONSTRAINT IF EXISTS inventory_items_branch_id_fkey;
    END IF;
END $$;

-- 2. Drop branch_id columns (only if table exists)
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name = 'staff') THEN
        ALTER TABLE staff DROP COLUMN IF EXISTS branch_id;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name = 'resources') THEN
        ALTER TABLE resources DROP COLUMN IF EXISTS branch_id;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name = 'bookings') THEN
        ALTER TABLE bookings DROP COLUMN IF EXISTS branch_id;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name = 'inventory_items') THEN
        ALTER TABLE inventory_items DROP COLUMN IF EXISTS branch_id;
    END IF;
END $$;

-- 3. Drop branches table
DROP TABLE IF EXISTS branches;