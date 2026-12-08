-- Preserve slot IDs used by clients and all existing booking time/price snapshots.
-- No running or historical slot is changed. Flyway applies this atomically.
LOCK TABLE schedules, time_slots, booking_items, booking_item_slots IN ACCESS EXCLUSIVE MODE;

CREATE TEMP TABLE split_slots ON COMMIT DROP AS
SELECT id AS original_id, gen_random_uuid() AS second_id, schedule_id, resource_id,
       start_time + interval '15 minutes' AS midpoint, end_time, is_booked
FROM time_slots
WHERE start_time > now() AND end_time - start_time = interval '30 minutes';

INSERT INTO time_slots (id, schedule_id, resource_id, start_time, end_time, is_booked)
SELECT second_id, schedule_id, resource_id, midpoint, end_time, is_booked FROM split_slots;

-- Restore legacy reservations before extending both old and current formats.
INSERT INTO booking_item_slots (booking_item_id, time_slot_id)
SELECT i.id, s.original_id FROM booking_items i JOIN split_slots s ON i.time_slot_id = s.original_id
ON CONFLICT DO NOTHING;

INSERT INTO booking_item_slots (booking_item_id, time_slot_id)
SELECT r.booking_item_id, s.second_id FROM booking_item_slots r JOIN split_slots s ON r.time_slot_id = s.original_id
ON CONFLICT DO NOTHING;

UPDATE time_slots t SET end_time = s.midpoint, version = t.version + 1
FROM split_slots s WHERE t.id = s.original_id;
