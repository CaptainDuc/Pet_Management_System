import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

const source = await readFile(new URL('../mobile/src/appointmentLifecycle.js', import.meta.url), 'utf8');
const mobile = await import(`data:text/javascript;base64,${Buffer.from(source).toString('base64')}`);
const { appointmentSection, appointmentTimeRange, groupAppointments, canChangeAppointment, canChangeAppointmentItem } = mobile;
const now = Date.parse('2026-12-03T08:30:00+07:00');
const make = (id, status, start, end, createdAt) => ({ id, status, createdAt, items: [{ startTime: start, endTime: end }] });
const olderSoon = make('older-soon', 'CONFIRMED', '2026-12-04T08:00:00+07:00', '2026-12-04T09:00:00+07:00', '2026-12-01T08:00:00Z');
const newerFar = make('newer-far', 'PENDING', '2026-12-10T08:00:00+07:00', '2026-12-10T09:00:00+07:00', '2026-12-03T01:00:00Z');
const endedConfirmed = make('past-confirmed', 'CONFIRMED', '2026-12-03T08:00:00+07:00', '2026-12-03T08:30:00+07:00');
const starting = make('starting', 'CONFIRMED', '2026-12-03T08:30:00+07:00', '2026-12-03T09:00:00+07:00');
const endedInProgress = { ...endedConfirmed, id: 'past-in-progress', status: 'IN_PROGRESS' };
const multi = { id: 'multi', status: 'IN_PROGRESS', items: [
  { startTime: '2026-12-03T08:20:00+07:00', endTime: '2026-12-03T09:00:00+07:00' },
  { startTime: '2026-12-03T07:50:00+07:00', endTime: '2026-12-03T08:20:00+07:00' },
] };
assert.equal(appointmentSection(endedConfirmed), 'upcoming', 'a waiting appointment remains visible after its planned end');
assert.equal(appointmentSection(endedInProgress), 'ongoing', 'care can run longer than scheduled');
assert.equal(appointmentSection(starting), 'upcoming', 'a confirmed appointment is waiting until staff start care');
assert.equal(appointmentSection(multi), 'ongoing');
assert.deepEqual(appointmentTimeRange(multi), { start: Date.parse('2026-12-03T00:50:00Z'), end: Date.parse('2026-12-03T02:00:00Z') });
for (const status of ['COMPLETED', 'CANCELLED', 'NO_SHOW']) assert.equal(appointmentSection({ ...newerFar, status }), 'history');
assert.equal(appointmentSection({ id: 'missing', status: 'CONFIRMED', items: [{ startTime: 'invalid', endTime: null }] }), 'upcoming');
const input = [olderSoon, newerFar, endedConfirmed, starting, endedInProgress, multi];
const original = input.map(item => item.id);
const groups = groupAppointments(input);
assert.deepEqual(groups.upcoming.map(item => item.id), ['starting', 'newer-far', 'past-confirmed', 'older-soon'], 'newest-created first, using appointment start when creation time is missing');
assert.equal(groups.ongoing.length, 2);
assert.equal(groups.history.length, 0);
assert.deepEqual(input.map(item => item.id), original, 'do not mutate API data');
assert.equal(new Set(Object.values(groups).flat().map(item => item.id)).size, input.length);
assert.equal(canChangeAppointment(endedConfirmed, now), false);
assert.equal(canChangeAppointment(starting, now), false);
assert.equal(canChangeAppointment({ ...olderSoon, status: 'CANCELLED' }, now), false);
assert.equal(canChangeAppointment(make('cutoff', 'PENDING', '2026-12-03T09:00:00+07:00', '2026-12-03T09:30:00+07:00'), now), true);
assert.equal(canChangeAppointment(make('too-close', 'PENDING', '2026-12-03T08:59:59+07:00', '2026-12-03T09:30:00+07:00'), now), false);
assert.equal(endedConfirmed.status, 'CONFIRMED');
assert.equal(canChangeAppointment({ ...olderSoon, items: olderSoon.items.map(item => ({ ...item, checkedInAt: '2026-12-03T08:00:00Z' })) }, now), false);
const partiallyPast = { ...olderSoon, items: [endedConfirmed.items[0], olderSoon.items[0]] };
assert.equal(canChangeAppointment(partiallyPast, now), false, 'whole-booking cancellation uses earliest start');
assert.equal(canChangeAppointmentItem(partiallyPast, partiallyPast.items[1], now), true, 'later services can still be moved');
assert.equal(canChangeAppointmentItem(partiallyPast, { ...partiallyPast.items[1], checkedInAt: '2026-12-03T08:00:00Z' }, now), false);
const webSource = await readFile(new URL('../web/src/pages/dashboard/appointmentLifecycle.js', import.meta.url), 'utf8');
const web = await import(`data:text/javascript;base64,${Buffer.from(webSource).toString('base64')}`);
assert.deepEqual(web.groupAppointments(input), groups, 'web/mobile grouping and ordering agree');
for (const clock of [now - 1, now, now + 30 * 60 * 1000]) {
  for (const booking of [...input, partiallyPast]) {
    assert.equal(web.canChangeAppointment(booking, clock), mobile.canChangeAppointment(booking, clock));
    for (const item of booking.items) assert.equal(web.canChangeAppointmentItem(booking, item, clock), mobile.canChangeAppointmentItem(booking, item, clock));
  }
}
console.log('PASS: status-based appointment groups, newest-created ordering, multi-service windows, terminal/missing data and change cutoff');
