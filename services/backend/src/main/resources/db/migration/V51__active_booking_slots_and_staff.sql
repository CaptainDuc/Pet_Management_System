-- Release the anchor as well as the reserved time slots for absent customers.
DROP INDEX uq_booking_items_active_slot;
DROP INDEX uq_booking_items_staff_slot;

CREATE UNIQUE INDEX uq_booking_items_active_slot ON booking_items(time_slot_id)
    WHERE time_slot_id IS NOT NULL AND status NOT IN ('CANCELLED', 'NO_SHOW');
CREATE UNIQUE INDEX uq_booking_items_staff_slot ON booking_items(staff_id, time_slot_id)
    WHERE time_slot_id IS NOT NULL AND status NOT IN ('CANCELLED', 'NO_SHOW');

-- Two different bookings can start concurrently, even in different shifts.
CREATE UNIQUE INDEX uq_booking_items_running_staff ON booking_items(staff_id)
    WHERE staff_id IS NOT NULL AND status = 'IN_PROGRESS';
