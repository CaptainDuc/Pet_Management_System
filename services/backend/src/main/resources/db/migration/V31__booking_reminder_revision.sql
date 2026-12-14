ALTER TABLE bookings ADD COLUMN reminder_revision UUID NOT NULL DEFAULT gen_random_uuid();

ALTER TABLE booking_reminder_dispatches ADD COLUMN reminder_revision UUID;
UPDATE booking_reminder_dispatches d SET reminder_revision = b.reminder_revision
FROM bookings b WHERE b.id = d.booking_id;
ALTER TABLE booking_reminder_dispatches ALTER COLUMN reminder_revision SET NOT NULL;
ALTER TABLE booking_reminder_dispatches DROP CONSTRAINT booking_reminder_dispatches_pkey;
ALTER TABLE booking_reminder_dispatches ADD PRIMARY KEY
    (booking_id, reminder_minutes, appointment_start, reminder_revision);
ALTER TABLE booking_reminder_dispatches DROP CONSTRAINT booking_reminder_dispatches_reminder_minutes_check;
ALTER TABLE booking_reminder_dispatches ADD CHECK (reminder_minutes IN (30, 60, 1440));
