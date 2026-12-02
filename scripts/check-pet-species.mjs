import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

for (const file of ['../web/src/utils/petSpecies.js', '../mobile/src/petSpecies.js']) {
  const source = await readFile(new URL(file, import.meta.url), 'utf8');
  const { PET_SPECIES, speciesValue, speciesLabel } = await import(`data:text/javascript;base64,${Buffer.from(source).toString('base64')}`);
  assert.deepEqual(PET_SPECIES, [{ value: 'DOG', label: 'Chó' }, { value: 'CAT', label: 'Mèo' }]);
  for (const value of ['DOG', 'Dog', ' Chó ']) {
    assert.equal(speciesValue(value), 'DOG'); assert.equal(speciesLabel(value), 'Chó');
  }
  for (const value of ['CAT', 'Cat', ' Mèo ']) {
    assert.equal(speciesValue(value), 'CAT'); assert.equal(speciesLabel(value), 'Mèo');
  }
  for (const value of [null, undefined, '', 'Rabbit', 'Thỏ', 'Hamster', 'Ch?']) {
    assert.equal(speciesValue(value), ''); assert.equal(speciesLabel(value), 'Chưa cập nhật loài');
  }
  console.log(`${file}: only dog/cat choices, Vietnamese labels and legacy-value handling passed`);
}
