export const coveredServiceIds = service => service.coveredServiceIds ?? service.includedServiceIds ?? [];
export const serviceCoverage = service => new Set([service.id, ...coveredServiceIds(service)]);

export function workConflict(item, selected) {
  const work = service => [service.id, ...(service.includedServiceIds ?? [])];
  const excludes = (a, b) => a.conflictingServiceIds?.some(id => work(b).includes(id));
  // A partial overlap must not remove unrelated steps of a previously chosen package.
  const partial = other => other.includedServiceIds?.some(id => item.includedServiceIds?.includes(id))
    && other.includedServiceIds.some(id => !coveredServiceIds(item).includes(id));
  return selected.find(other => other.id !== item.id && (excludes(item, other) || excludes(other, item) || partial(other)));
}

export function matchesService(service, query) {
  const fold = value => value.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replaceAll('đ', 'd');
  return fold([service.name, service.description].join(' ')).includes(fold(query.trim()));
}

export function componentLabel(service, catalog) {
  if (!service.includedServiceIds?.length) return '';
  const names = catalog.filter(item => service.includedServiceIds.includes(item.id)).map(item => item.name);
  return names.length ? 'Bao gồm: ' + names.join(', ') : '';
}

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

export function toggleService(ids, service, services) {
  if (ids.includes(service.id)) return ids.filter(id => id !== service.id);
  if (workConflict(service, services.filter(item => ids.includes(item.id)))) return ids;
  if (services.some(item => ids.includes(item.id) && coveredServiceIds(item).includes(service.id))) return ids;
  const coverage = serviceCoverage(service);
  return [...ids.filter(id => {
    const selected = services.find(item => item.id === id);
    return selected && ![...serviceCoverage(selected)].some(component => coverage.has(component));
  }), service.id];
}

export function rebookingDraft(booking, pets, catalog) {
  const petId = pets.some(pet => pet.id === booking.petId) ? booking.petId : '';
  const items = booking.items || [];
  let serviceIds = [];
  const unavailable = new Set();
  for (const item of items) {
    const service = catalog.find(service => service.id === item.serviceId && service.isActive !== false);
    if (!service) unavailable.add(item.serviceName || 'Dịch vụ cũ');
    else if (!serviceIds.includes(service.id)) serviceIds = toggleService(serviceIds, service, catalog);
  }
  const overlap = items.some(item => !serviceIds.includes(item.serviceId)
    && catalog.some(service => service.id === item.serviceId && service.isActive !== false));
  const notice = [
    !petId && 'Hồ sơ thú cưng của lịch trước không còn trong danh sách. Vui lòng chọn bé cho lịch mới.',
    unavailable.size > 0 && `Dịch vụ hiện không còn nhận đặt: ${[...unavailable].join(', ')}.`,
    overlap && 'Một số dịch vụ trùng nội dung với combo hiện tại. Vui lòng kiểm tra lại lựa chọn.',
  ].filter(Boolean).join(' ');
  return { petId, serviceIds, notice };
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
