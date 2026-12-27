import assert from 'node:assert/strict';
import test from 'node:test';
import { groupCompletedVisits, matchesVisit, visitCode, visitHour } from './visitLookup.js';

const visit = {
  bookingId: 'aabbeedd-cc77-4842-9090-ffffffffffff',
  petName: 'Bông', customerName: 'Lê Minh Đức',
};
const bath = { ...visit, itemId: 'bath', serviceName: 'Tắm vệ sinh', careResult: 'Đã sấy',
  scheduledAt: '2026-12-15T02:00:00Z', startedAt: '2026-12-15T01:30:00Z', completedAt: '2026-12-15T02:30:00Z' };
const nails = { ...visit, itemId: 'nails', serviceName: 'Cắt móng', completedAt: '2026-12-15T02:45:00Z' };

test('the invoice picker and visit history match unaccented names, codes and any service', () => {
  const booking = { ...visit, id: visit.bookingId, items: [bath, nails] };
  const [history] = groupCompletedVisits([nails, bath]);
  for (const row of [booking, history]) {
    for (const query of ['BONG', 'minh duc', 'Cắt móng', 'tam ve', ' bk-AAbbeedd ', '']) {
      assert.equal(matchesVisit(row, query), true);
    }
    assert.equal(matchesVisit(row, 'Mèo Mướp'), false);
    assert.equal(visitCode(row.id), 'BK-AABBEEDD');
  }
});

test('services within a visit follow care order and retain individual results and actual start times', () => {
  const visits = groupCompletedVisits([nails, { ...bath, bookingId: 'other' }, bath]);
  assert.equal(visits.length, 2);
  assert.deepEqual(visits[0].items.map(i => i.itemId), ['bath', 'nails']);
  assert.equal(visitHour(visits[0].items[0].stamp), '08:30');
  assert.equal(visits[0].items[0].careResult, 'Đã sấy');
  assert.equal(visits[0].items[1].stamp, nails.completedAt);
});

test('different days of one booking stay separate and use the clinic time zone for date filtering', () => {
  const old = { ...visit, itemId: 'old', scheduledAt: '2026-12-13T17:30:00Z' };
  const visits = groupCompletedVisits([bath, old]);
  assert.deepEqual(visits.map(v => v.dateKey), ['2026-12-15', '2026-12-14']);
  assert.equal(visits[1].items[0].stamp, old.scheduledAt);
});
