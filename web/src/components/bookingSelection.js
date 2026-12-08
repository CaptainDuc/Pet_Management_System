export const serviceCoverage = service => new Set([service.id, ...(service.includedServiceIds || [])]);

export function groupServices(services, categories = []) {
  const comboCategories = new Set(categories.filter(category => /\bcombo\b/i.test(category.name)).map(category => category.id));
  const basics = [], combos = [];
  for (const service of services) {
    if (service.includedServiceIds?.length || comboCategories.has(service.categoryId)) combos.push(service);
    else basics.push(service);
  }
  return [
    { id: 'bang-gia', title: 'Dịch vụ cơ bản', items: basics },
    { id: 'combo', title: 'Combo', items: combos },
  ];
}

export function toggleService(ids, service, services, single = false) {
  if (ids.includes(service.id)) return ids.filter(id => id !== service.id);
  if (single) return [service.id];
  const coverage = serviceCoverage(service);
  return [...ids.filter(id => {
    const selected = services.find(item => item.id === id);
    return selected && ![...serviceCoverage(selected)].some(component => coverage.has(component));
  }), service.id];
}

export const slotGroupKey = slot => JSON.stringify([
  slot.branchId || slot.branchName || '', slot.resourceId || '', slot.startTime, slot.endTime,
]);

export function groupSlotTimes(slots) {
  const groups = new Map();
  slots.forEach(slot => {
    const key = slotGroupKey(slot);
    if (!groups.has(key)) groups.set(key, slot);
  });
  return [...groups.values()].sort((a, b) => Date.parse(a.startTime) - Date.parse(b.startTime));
}
