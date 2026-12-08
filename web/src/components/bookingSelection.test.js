import test from 'node:test';
import assert from 'node:assert/strict';
import { componentLabel, toggleService, groupSlotTimes, slotGroupKey } from './bookingSelection.js';

const ear = { id: 'ear' }, nail = { id: 'nail' }, teeth = { id: 'teeth' };
const hygiene = { id: 'hygiene', includedServiceIds: ['ear', 'nail'] };
const bath = { id: 'bath', includedServiceIds: ['ear', 'nail', 'wash'] };
const catalog = [ear, nail, teeth, hygiene, bath];

test('a combo lists its actual steps and prevents charging for equivalent standalone services', () => {
  const trim = { id: 'trim', name: 'Cắt móng' };
  const file = { id: 'file', name: 'Cắt & mài dũa móng' };
  const combo = { id: 'combo', includedServiceIds: ['file'], coveredServiceIds: ['file', 'trim'] };
  const services = [trim, file, combo, teeth];
  assert.equal(componentLabel(combo, services), 'Bao gồm: Cắt & mài dũa móng');
  assert.deepEqual(toggleService(['trim', 'teeth'], combo, services), ['teeth', 'combo']);
  assert.deepEqual(toggleService(['combo'], trim, services), ['combo']);
});

test('a combo replaces included items and overlapping combos, retaining unrelated services', () => {
  assert.deepEqual(toggleService(['ear', 'nail', 'teeth'], hygiene, catalog), ['teeth', 'hygiene']);
  assert.deepEqual(toggleService(['hygiene', 'teeth'], bath, catalog), ['teeth', 'bath']);
  assert.deepEqual(toggleService(['hygiene', 'teeth'], hygiene, catalog), ['teeth']);
});

test('sequential selection retains independent items and ignores included services', () => {
  assert.deepEqual(toggleService(['ear'], teeth, catalog), ['ear', 'teeth']);
  assert.deepEqual(toggleService(['hygiene'], ear, catalog), ['hygiene']);
});

test('time groups retain location, resource and duration, and preserve the first representative', () => {
  const first = { slotId: 'first', branchName: 'A', startTime: '2026-12-09T08:00:00+07:00', endTime: '2026-12-09T08:30:00+07:00' };
  const same = { ...first, slotId: 'second' };
  const otherBranch = { ...first, slotId: 'branch-b', branchName: 'B' };
  const longer = { ...first, slotId: 'longer', endTime: '2026-12-09T09:00:00+07:00' };
  const resource = { ...first, slotId: 'room', resourceId: 'room' };
  assert.equal(slotGroupKey(first), slotGroupKey(same));
  assert.deepEqual(groupSlotTimes([first, same, otherBranch, longer, resource]).map(s => s.slotId), ['first', 'branch-b', 'longer', 'room']);
});
