import test from 'node:test';
import assert from 'node:assert/strict';
import { appointmentProgressLabel } from '../../components/appointmentProgress.js';
import { appointmentSection, canCustomerCancelAppointment, groupAppointments, isActiveAppointment, isOverdueAppointment } from './appointmentLifecycle.js';

test('a multi-service visit follows reception and care updates through completion', () => {
  const checkedInAt = '2026-11-25T09:00:00Z';
  const item = { status: 'CONFIRMED', endTime: '2026-11-25T09:30:00Z' };
  const other = { ...item, endTime: '2026-11-25T10:00:00Z' };
  function check(status, items, section, label) {
    assert.equal(appointmentSection({ status, items }, Date.parse(checkedInAt)), section);
    assert.equal(appointmentProgressLabel({ status, items }), label);
  }
  check('PENDING', [], 'upcoming', 'Chờ xác nhận');
  check('CONFIRMED', [item, other], 'upcoming', 'Chờ tiếp đón');
  check('CONFIRMED', [{ ...item, checkedInAt }, other], 'upcoming', 'Đã đến · Chờ chăm sóc');
  check('IN_PROGRESS', [{ ...item, status: 'IN_PROGRESS', checkedInAt }, other], 'ongoing', 'Đang chăm sóc');
  const completed = { ...item, status: 'COMPLETED', checkedInAt };
  check('IN_PROGRESS', [completed, other], 'ongoing', 'Đang chăm sóc');
  check('COMPLETED', [completed, { ...other, status: 'COMPLETED' }], 'history', 'Đã hoàn thành');
  check('CANCELLED', [item], 'history', 'Đã hủy');
  check('NO_SHOW', [item], 'history', 'Khách không đến');
});

test('the scheduled window controls the customer tabs even if progress updates are missing', () => {
  const start = Date.parse('2026-12-13T08:30:00+07:00');
  const end = Date.parse('2026-12-13T09:30:00+07:00');
  const items = [
    { startTime: '2026-12-13T09:00:00+07:00', endTime: '2026-12-13T02:30:00Z' },
    { startTime: '2026-12-13T01:30:00Z', endTime: '2026-12-13T09:00:00+07:00' },
  ];
  const visits = ['PENDING', 'CONFIRMED', 'IN_PROGRESS'].map(status => ({ status, items }));
  assert.equal(appointmentSection(visits[1], start - 1), 'upcoming');
  assert.equal(groupAppointments(visits, start).ongoing.length, 3);
  assert.equal(groupAppointments(visits, end - 1).ongoing.length, 3);
  assert.deepEqual(groupAppointments(visits, end), { upcoming: [], ongoing: [], history: visits });
  assert.equal(isOverdueAppointment(visits[2], end), true);
  assert.equal(isOverdueAppointment({ status: 'COMPLETED', items }, end), false);
  assert.deepEqual(visits.map(v => v.status), ['PENDING', 'CONFIRMED', 'IN_PROGRESS']);
});

test('customer cancellation closes within thirty minutes of the appointment', () => {
  const now = new Date('2026-11-25T10:00:00Z');
  assert.equal(canCustomerCancelAppointment('CONFIRMED', '2026-11-25T10:31:00Z', now), true);
  assert.equal(canCustomerCancelAppointment('CONFIRMED', '2026-11-25T10:30:00Z', now), true);
  assert.equal(canCustomerCancelAppointment('CONFIRMED', '2026-11-25T10:29:00Z', now), false);
  assert.equal(canCustomerCancelAppointment('NO_SHOW', '2026-11-25T10:31:00Z', now), false);
});

test('no-show bookings are retained as history, not active appointments', () => {
  assert.equal(isActiveAppointment('CONFIRMED'), true);
  assert.equal(isActiveAppointment('NO_SHOW'), false);
  assert.equal(isActiveAppointment('CANCELLED'), false);
  assert.equal(isActiveAppointment('COMPLETED'), false);
});
