import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mergeProfile, preferenceChange, profileSummary } from './preferenceView.js';
import { serviceScopes } from './recommendation.js';

const weights = { price: 52.5, duration: 32.5, history: 15 };
const row = { revision: 2, before: weights, after: weights, reasons: ['LOW_PRICE'], createdAt: '2026-12-19T07:00:00Z' };
const profile = { petId: 'mimi', available: true, paused: false, weights,
  feedbackCount: 2, resetRevision: 1, version: 1, history: [row], nextBefore: 2 };

test('Preference history stays with the same pet and version across pages', () => {
  const page = { ...profile, nextBefore: null, history: [{ ...row, revision: 1 }] };
  assert.equal(mergeProfile('mimi', page, profile).history.length, 2);
  assert.throws(() => mergeProfile('other', page));
  assert.throws(() => mergeProfile('mimi', { ...page, version: 2 }, profile), { status: 409 });
  assert.throws(() => mergeProfile('mimi', { ...page, weights: { price: -1 } }));
  assert.match(preferenceChange(row).reasons, /Giá cả/);
});
test('Learning status and new service filters are explicit', () => {
  assert.match(profileSummary(profile), /1 phản hồi/);
  assert.match(profileSummary({ ...profile, paused: true }), /tạm dừng/);
  assert.match(profileSummary({ ...profile, resetRevision: 2 }), /mặc định/);
  assert.equal(new Set(serviceScopes.map(([,message]) => message)).size, 3);
});
