import test from 'node:test';
import assert from 'node:assert/strict';
import { groupPendingVisits } from './visitAssignments.js';

const first = {
  bookingId: 'booking', itemId: 'first', slotId: 'one', serviceName: 'Tắm',
  status: 'PENDING', startTime: '2026-12-28T08:00:00+07:00', endTime: '2026-12-28T09:00:00+07:00',
};
const second = { ...first, itemId: 'second', slotId: 'two', serviceName: 'Chải lông',
  startTime: first.endTime, endTime: '2026-12-28T09:30:00+07:00' };
const third = { ...first, itemId: 'third', slotId: 'three', serviceName: 'Cắt móng',
  startTime: second.endTime, endTime: '2026-12-28T09:45:00+07:00' };

test('one assignment covers all consecutive services, even with another booking in between', () => {
  const other = { ...second, bookingId: 'other' };
  const rows = groupPendingVisits([first, other, second, third]);
  assert.equal(rows.length, 2);
  assert.equal(rows[0].itemId, first.itemId);
  assert.equal(rows[0].slotId, first.slotId);
  assert.equal(rows[0].serviceName, 'Tắm · Chải lông · Cắt móng');
  assert.equal(rows[0].endTime, third.endTime);
  assert.deepEqual(rows[0].assignmentItems, [first, second, third]);
  assert.equal(rows[1].bookingId, 'other');
  assert.equal(first.serviceName, 'Tắm');
});

test('independent times, different preferences and assigned rows keep their own actions', () => {
  assert.equal(groupPendingVisits([first, third]).length, 2);
  assert.equal(groupPendingVisits([first, { ...second, preferredStaffId: 'staff' }]).length, 2);
  const assigned = [first, second, third].map(row => ({ ...row, staffName: 'Lan', status: 'CONFIRMED' }));
  assert.deepEqual(groupPendingVisits(assigned), assigned);
});
