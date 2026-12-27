ALTER TABLE booking_items ADD COLUMN service_name VARCHAR(255);

-- Existing bookings predate name snapshots. Never rewrite issued invoice lines.
UPDATE booking_items i SET service_name = s.name FROM services s WHERE s.id = i.service_id;
ALTER TABLE booking_items ALTER COLUMN service_name SET NOT NULL;

-- Imports and older writers may only supply the service id.
CREATE FUNCTION snapshot_booking_service_name() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    SELECT name INTO NEW.service_name FROM services WHERE id = NEW.service_id;
    RETURN NEW;
END;
$$;
CREATE TRIGGER snapshot_booking_service_name BEFORE INSERT ON booking_items
    FOR EACH ROW WHEN (NEW.service_name IS NULL) EXECUTE FUNCTION snapshot_booking_service_name();
