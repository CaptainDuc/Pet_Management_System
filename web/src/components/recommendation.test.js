import { test } from 'node:test';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { canRefine, displayed, feedbackFailure, feedbackReceived, learningResult, matchesOffer,
  mergePrompts, optionKey, planTracking } from './recommendation.js';

const legacy = { id: randomUUID(), action: 'PLAN', label: 'Dưỡng mượt', detail: 'Giá theo bảng dịch vụ' };
const tracking = { recommendationId: randomUUID(), optionId: randomUUID() };
const plan = { ...legacy, ...tracking, rank: 1, modelVersion: 'adaptive-v2', feedbackEligible: false };
const prompt = { ...tracking, feedbackEligible: true, feedbackDeadline: '2026-12-19T11:00:00Z' };
const another = () => ({ ...prompt, recommendationId: randomUUID(), optionId: randomUUID() });
const now = Date.parse('2026-12-18T12:00:00Z');

test('Explanations require offered IDs, consistent ranks and same recommendation', () => {
  const row = { optionId: plan.optionId, rank: 1, name: 'A', totalPrice: 0, durationMinutes: 15,
    extras: [], components: [], score: 90 };
  const detail = { recommendationId: plan.recommendationId, options: [row], modelVersion: plan.modelVersion,
    needs: [], comparisons: [], basis: 'Lần này' };
  const valid = patch => matchesOffer({ ...detail, ...patch }, plan.recommendationId, [plan]);
  assert.ok(valid({}));
  for (const invalid of [{ recommendationId: randomUUID() }, { rankingMode: 'MIXED_V1' },
    { options: [row, row] }, { options: [{ ...row, rank: 2 }] }, { options: [null] },
    { options: [{ ...row, optionId: randomUUID() }] }, { options: [{ ...row, totalPrice: null }] },
    { comparisons: [{ higherId: plan.optionId, lowerId: randomUUID(), priceDelta: 0, minutesDelta: 0, scoreDelta: 0 }] }])
    assert.equal(valid(invalid), false);
});

test('Only a new, complete transaction can show changes including unchanged percentages', () => {
  const row = { beforePercent: 33.33, afterPercent: 33.33, deltaPoints: 0 };
  const summary = { previousRevision: 1, currentRevision: 2, price: row, duration: row, history: row };
  const response = { ...tracking, reasons: ['SHORT_DURATION', 'LOW_PRICE'], feedbackCount: 2,
    duplicate: false, preferenceUpdated: true, learningSummary: summary };
  assert.deepEqual(learningResult(response).reasons, response.reasons);
  for (const patch of [{ duplicate: true }, { preferenceUpdated: false }, { feedbackCount: 3 },
    { learningSummary: null }, { learningSummary: { ...summary, price: { ...row, deltaPoints: 1 } } }])
    assert.equal(learningResult({ ...response, ...patch }), null);
});

test('Legacy, tracked V1 and V2 have distinct safe PLAN payloads', () => {
  assert.deepEqual(planTracking(legacy, [legacy]), {});
  for (const modelVersion of ['knowledge-based-v1', 'adaptive-v2']) {
    const card = { ...plan, modelVersion };
    assert.deepEqual(planTracking(card, [card]), tracking);
  }
  for (const changes of [{ optionId: undefined }, { recommendationId: 'invalid' }, { rank: 0 },
    { modelVersion: null }, { feedbackEligible: true }, { optionId: legacy.id }, { action: 'PRODUCT' }]) {
    const card = { ...plan, ...changes };
    assert.equal(planTracking(card, [card]), null);
  }
  assert.equal(planTracking(plan, [plan, { ...plan, id: randomUUID() }]), null);
  assert.equal(planTracking(legacy, [legacy, { ...plan, id: randomUUID() }]), null);
});

test('Priority actions need an unambiguous service offer with pet and Advice context', () => {
  const offer = { stage: 'ADVICE', choices: [plan], petId: randomUUID() };
  assert.equal(canRefine(offer), true);
  for (const change of [{ stage: 'SLOT' }, { petId: null }, { choices: [] }, { choices: [legacy] },
    { tools: ['recommend_products'] }, { choices: [{ ...plan, variantIds: ['one'] }] },
    { choices: [plan, { ...plan, ...another(), id: randomUUID(), feedbackEligible: false }] }]) {
    assert.equal(canRefine({ ...offer, ...change }), false);
  }
});

test('Only matching acknowledgements count, including canonical duplicate feedback', () => {
  const event = { ...tracking, eventType: 'DISPLAYED', recordedAt: new Date(now).toISOString(), duplicate: false };
  assert.ok(displayed(event, plan));
  for (const change of [{ optionId: randomUUID() }, { recordedAt: null }, { eventType: 'SELECTED' }]) {
    assert.equal(displayed({ ...event, ...change }, plan), false);
  }
  const item = { ...prompt, reasons: ['SHORT_DURATION', 'LOW_PRICE'] };
  const duplicate = { ...tracking, reasons: [...item.reasons].reverse(), duplicate: true, preferenceUpdated: false };
  assert.ok(feedbackReceived(duplicate, item));
  assert.equal(feedbackReceived({ ...duplicate, reasons: ['LOW_PRICE'] }, item), false);
  assert.equal(feedbackReceived({ ...duplicate, preferenceUpdated: true }, item), false);
  assert.equal(feedbackReceived(undefined, item), false);
});

test('Prompt queue keeps the current selection first and drops expired, duplicate or dismissed items', () => {
  const skip = another();
  const valid = Array.from({ length: 6 }, another);
  const pendingFeedback = [prompt, { ...another(), feedbackEligible: false }, { ...another(), feedbackDeadline: '123' },
    { ...another(), feedbackDeadline: new Date(now).toISOString() }, skip, ...valid];
  const items = mergePrompts([], { feedbackPrompt: prompt, pendingFeedback }, { [optionKey(skip)]: now + 500 }, true, now);
  assert.deepEqual(items.map(item => item.key), [prompt, ...valid.slice(0, 4)].map(optionKey));
  assert.deepEqual(items.map(item => item.current), [true, false, false, false, false]);
  assert.equal(mergePrompts(items, {}, {}, true, now).length, 0);
});

test('Later turns preserve unsent reasons and do not reassign the old choice to the active pet', () => {
  const [selected] = mergePrompts([], { feedbackPrompt: prompt }, {}, false, now);
  const waiting = { ...selected, reasons: ['LOW_PRICE'], retry: true };
  const [next] = mergePrompts([waiting], { stage: 'SLOT', petId: randomUUID() }, {}, false, now);
  assert.equal(next.key, selected.key);
  assert.ok(next.retry);
  assert.deepEqual(next.reasons, ['LOW_PRICE']);
  assert.equal(next.current, false);
  assert.equal(next.petId, undefined);
  assert.equal(mergePrompts([next], { pendingFeedback: [{ ...prompt, feedbackDeadline: '2026-12-20T11:00:00Z' }] },
    {}, true, now)[0].deadline, selected.deadline);
  assert.deepEqual(mergePrompts([next], { feedbackPrompt: { ...prompt, feedbackEligible: false } }, {}, false, now), []);
});

test('Feedback errors separate recoverable data, replayable transport failures and terminal outcomes', () => {
  assert.match(feedbackFailure({ status: 400 }).error, /chưa hợp lệ/);
  for (const status of [0, 503, 504]) assert.ok(feedbackFailure({ status }).retry);
  for (const status of [401, 403, 404, 410, 422]) assert.ok(feedbackFailure({ status }).notice);
  for (const [message, pattern] of [['ADAPTIVE_DISABLED', /tạm ngừng/], ['OPTION_NOT_SELECTED', /chưa được chọn/],
    ['FEEDBACK_CONFLICT', /ghi nhận trước đó/]]) {
    assert.match(feedbackFailure({ status: 409, message }).notice, pattern);
  }
});
