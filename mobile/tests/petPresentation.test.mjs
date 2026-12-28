import test from 'node:test';
import assert from 'node:assert/strict';
import { parsePetWeight } from '../src/petPresentation.js';

test('Vietnamese decimal pad and dot input submit the same weight in kilograms', () => {
  for (const text of ['4,5', '4.5', ' 4,5 kg ', '4,5kg', '4.5KG', 4.5]) {
    assert.equal(parsePetWeight(text), 4.5);
  }
  assert.equal(parsePetWeight(',5'), 0.5);
});

test('Empty weight remains optional and malformed values cannot be partially parsed', () => {
  for (const text of ['', '  ', undefined, null]) assert.equal(parsePetWeight(text), null);
  for (const text of [0, '-1', '0,00', '4..5', '4,5.6', 'kg', '2lb', '2e2', 'Infinity', '4kg5']) {
    assert.ok(Number.isNaN(parsePetWeight(text)), String(text));
  }
});
