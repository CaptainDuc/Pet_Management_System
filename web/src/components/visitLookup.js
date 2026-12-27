const timeZone = 'Asia/Ho_Chi_Minh';
const day = new Intl.DateTimeFormat('sv-SE', { timeZone });
const date = new Intl.DateTimeFormat('vi-VN', { timeZone, day: '2-digit', month: '2-digit', year: 'numeric' });
const time = new Intl.DateTimeFormat('vi-VN', { timeZone, hour: '2-digit', minute: '2-digit' });

export const visitCode = id => 'BK-' + id.slice(0, 8).toUpperCase();
export const visitDate = stamp => stamp ? date.format(new Date(stamp)) : 'Chưa có ngày';
export const visitHour = stamp => stamp ? time.format(new Date(stamp)) : '';
const fold = value => value.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replaceAll('đ', 'd');

export function matchesVisit(visit, search) {
  const query = search.trim();
  if (!query) return true;
  const fields = [visitCode(visit.id), visit.petName, visit.customerName, ...visit.items.map(item => item.serviceName)];
  return fold(fields.join(' ')).includes(fold(query));
}

export function groupCompletedVisits(rows) {
  const visits = new Map();
  for (const row of rows) {
    const stamp = row.startedAt || row.scheduledAt || row.completedAt;
    const dateKey = stamp ? day.format(new Date(stamp)) : '';
    const key = row.bookingId + '/' + dateKey;
    if (!visits.has(key)) {
      visits.set(key, {
        id: row.bookingId, key, dateKey, petName: row.petName, customerName: row.customerName, items: [],
      });
    }
    visits.get(key).items.push({ ...row, stamp });
  }
  // The API returns newest completions first. Show the steps within each visit in care order.
  for (const visit of visits.values()) {
    visit.items.sort((a, b) => Date.parse(a.stamp) - Date.parse(b.stamp));
  }
  return [...visits.values()];
}
