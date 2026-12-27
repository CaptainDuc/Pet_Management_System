const timeZone = 'Asia/Ho_Chi_Minh';
const date = new Intl.DateTimeFormat('vi-VN', { timeZone, dateStyle: 'short' });
const time = new Intl.DateTimeFormat('vi-VN', { timeZone, timeStyle: 'short' });

export function visitTime(visit, includeDate = false) {
  const start = new Date(visit.startTime);
  const day = includeDate ? date.format(start) + ' · ' : '';
  const end = visit.endTime ? ' – ' + time.format(new Date(visit.endTime)) : '';
  return day + time.format(start) + end;
}

// Both queues are ordered by start time, with different bookings interleaved.
export function groupPendingVisits(rows) {
  const visits = [];
  const lastByBooking = new Map();
  for (const row of rows) {
    if (row.staffName || row.checkedInAt || !['PENDING', 'CONFIRMED'].includes(row.status)) {
      visits.push(row);
      lastByBooking.delete(row.bookingId);
      continue;
    }
    const previous = lastByBooking.get(row.bookingId);
    if (previous && previous.preferredStaffId === row.preferredStaffId
      && Date.parse(previous.endTime) === Date.parse(row.startTime)) {
      previous.assignmentItems.push(row);
      previous.serviceName += ' · ' + row.serviceName;
      previous.endTime = row.endTime;
    } else {
      const visit = { ...row, assignmentItems: [row] };
      visits.push(visit);
      lastByBooking.set(row.bookingId, visit);
    }
  }
  return visits;
}
