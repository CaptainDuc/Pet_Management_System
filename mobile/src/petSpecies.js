export const PET_SPECIES = [{ value: 'DOG', label: 'Chó' }, { value: 'CAT', label: 'Mèo' }];

export const speciesValue = value => ({ DOG: 'DOG', 'CHÓ': 'DOG', CAT: 'CAT', 'MÈO': 'CAT' }[String(value || '').trim().toUpperCase()] || '');
export const speciesLabel = value => PET_SPECIES.find(item => item.value === speciesValue(value))?.label || 'Chưa cập nhật loài';
