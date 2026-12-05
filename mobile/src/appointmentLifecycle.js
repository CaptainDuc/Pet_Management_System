const finished = new Set(['COMPLETED', 'CANCELLED', 'NO_SHOW']);
const timestamp = value => {
  const parsed = Date.parse(value);
  return Number.isFinite(parsed) ? parsed : null;
};

export function appointmentTimeRange(booking) {
  const starts = (booking.items || []).map(item => timestamp(item.startTime)).filter(value => value !== null);
  const ends = (booking.items || []).map(item => timestamp(item.endTime)).filter(value => value !== null);
  return { start: starts.length ? Math.min(...starts) : null, end: ends.length ? Math.max(...ends) : null };
}

export function appointmentSection(booking, now = Date.now()) {
  if (finished.has(booking.status)) return 'history';
  const { start, end } = appointmentTimeRange(booking);
  if (start !== null && start > now && ['PENDING', 'CONFIRMED'].includes(booking.status)) return 'upcoming';
  if (start !== null && end !== null && start <= now && now < end) return 'ongoing';
  return 'history';
}

export function groupAppointments(bookings, now = Date.now()) {
  const groups = { upcoming: [], ongoing: [], history: [] };
  const created = booking => timestamp(booking.createdAt) ?? appointmentTimeRange(booking).start ?? 0;
  for (const booking of [...bookings].sort((a, b) => created(b) - created(a))) {
    groups[appointmentSection(booking, now)].push(booking);
  }
  return groups;
}

export function canChangeAppointment(booking, now = Date.now()) {
  const { start } = appointmentTimeRange(booking);
  return ['PENDING', 'CONFIRMED'].includes(booking.status) && !(booking.items || []).some(item => item.checkedInAt)
    && start !== null && start - now >= 30 * 60 * 1000;
}

export function canChangeAppointmentItem(booking, item, now = Date.now()) {
  const start = timestamp(item.startTime);
  return ['PENDING', 'CONFIRMED'].includes(booking.status) && !item.checkedInAt
    && ['PENDING', 'CONFIRMED'].includes(item.status || booking.status)
    && start !== null && start - now >= 30 * 60 * 1000;
}
