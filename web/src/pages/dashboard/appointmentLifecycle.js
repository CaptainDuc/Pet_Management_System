const CANCELLATION_CUTOFF_MS = 30 * 60 * 1000;
const HISTORY_STATUSES = new Set(['CANCELLED', 'COMPLETED', 'NO_SHOW']);

export function canCustomerCancelAppointment(status, appointmentStart, now = new Date()) {
  const start = Date.parse(appointmentStart);
  return ['PENDING', 'CONFIRMED'].includes(status)
    && Number.isFinite(start)
    && start - now.getTime() >= CANCELLATION_CUTOFF_MS;
}

export function isActiveAppointment(status) {
  return !HISTORY_STATUSES.has(status);
}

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
  if (!isActiveAppointment(booking.status)) return 'history';
  const { start, end } = appointmentTimeRange(booking);
  if (start !== null && start > now && ['PENDING', 'CONFIRMED'].includes(booking.status)) return 'upcoming';
  if (start !== null && end !== null && start <= now && now < end) return 'ongoing';
  return 'history';
}

export function groupAppointments(bookings, now = Date.now()) {
  const groups = { upcoming: [], ongoing: [], history: [] };
  const created = booking => timestamp(booking.createdAt) ?? appointmentTimeRange(booking).start ?? 0;
  for (const booking of [...bookings].sort((a, b) => created(b) - created(a))) groups[appointmentSection(booking, now)].push(booking);
  return groups;
}

export function canChangeAppointment(booking, now = Date.now()) {
  const { start } = appointmentTimeRange(booking);
  return ['PENDING', 'CONFIRMED'].includes(booking.status) && !(booking.items || []).some(item => item.checkedInAt)
    && start !== null && start - now >= CANCELLATION_CUTOFF_MS;
}

export function canChangeAppointmentItem(booking, item, now = Date.now()) {
  return !item.checkedInAt && ['PENDING', 'CONFIRMED'].includes(item.status || booking.status)
    && canCustomerCancelAppointment(booking.status, item.startTime, new Date(now));
}
