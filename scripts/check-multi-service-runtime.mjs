// Local integration smoke test. Uses the existing test customer and cancels every
// created appointment. Generates a VietQR order only; never initiates a transfer.
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

const api = 'http://localhost:8000/api/v1';
const credentials = (await readFile('TAI_KHOAN_KIEM_THU.local.txt', 'utf8'))
  .match(/Email:\s*(customer\.test@[^\s]+)\s*\r?\nMat khau:\s*([^\r\n]+)/i);
assert.ok(credentials, 'Local test customer is required');
let token;
async function request(path, body, method = body === undefined ? 'GET' : 'POST') {
  const response = await fetch(api + path, { method, headers: { 'Content-Type': 'application/json', ...(token && { Authorization: `Bearer ${token}` }) }, body: body === undefined ? undefined : JSON.stringify(body) });
  const result = await response.json();
  assert.ok(response.ok, `${method} ${path}: ${response.status} ${result.message || ''}`);
  return result.data ?? result;
}
token = (await request('/auth/login', { email: credentials[1], password: credentials[2].trim() })).accessToken;
const pet = (await request('/pets?size=50')).content[0];
assert.ok(pet, 'Local test customer needs a pet');
const catalog = (await request('/services?size=50')).content;
const id = number => `ca4e1000-0000-4000-8000-${String(number).padStart(12, '0')}`;
for (let number = 1; number <= 16; number++) assert.equal(catalog.some(s => s.id === id(number)), number !== 3, `service ${number}`);
assert.equal(catalog.find(s => s.id === id(16)).durationMinutes, 75);
const localTime = instant => new Intl.DateTimeFormat('en-GB', { timeZone: 'Asia/Ho_Chi_Minh',
  hour: '2-digit', minute: '2-digit' }).format(new Date(instant));
const tomorrow = new Date(); tomorrow.setDate(tomorrow.getDate() + 1);
const date = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Ho_Chi_Minh' }).format(tomorrow);
for (const [numbers, preferred] of [[[9], false], [[9, 10], false], [[15, 13], false], [[16], false], [[1], true]]) {
  const chosen = numbers.map(number => catalog.find(s => s.id === id(number)));
  const result = await request(`/schedules/slots/available?date=${date}&serviceIds=${chosen.map(s => s.id).join(',')}`);
  for (const group of result.staff) for (const candidate of group.slots) {
    const start = localTime(candidate.startTime), end = localTime(candidate.endTime);
    assert.ok((start >= '08:00' && end <= '11:30') || (start >= '13:00' && end <= '16:30'),
      `window outside operating hours: ${start}–${end}`);
  }
  const worker = result.staff.find(group => group.slots.length);
  assert.ok(worker, `available worker for ${numbers}`);
  const slot = worker.slots[0];
  const minutes = chosen.reduce((sum, service) => sum + service.durationMinutes, 0);
  assert.equal((Date.parse(slot.endTime) - Date.parse(slot.startTime)) / 60000, minutes);
  let booking;
  try {
    booking = await request('/bookings', { petId: pet.id, schedulingMode: 'SEQUENTIAL', items: chosen.map(service => ({ serviceId: service.id, timeSlotId: slot.slotId, preferredStaffId: preferred ? worker.staffId : null })) });
    assert.equal(booking.items.length, numbers.length);
    assert.equal(booking.items.reduce((sum, item) => sum + (Date.parse(item.endTime) - Date.parse(item.startTime)) / 60000, 0), minutes);
    assert.equal(booking.items.reduce((sum, item) => sum + Number(item.unitPrice), 0), chosen.reduce((sum, service) => sum + Number(service.basePrice), 0));
    if (preferred) assert.equal(booking.items[0].preferredStaffId, worker.staffId);
    if (numbers.length === 2 && numbers[0] === 9) {
      const payment = await request('/payments/create', { bookingId: booking.id, amount: 1 });
      assert.equal(Number(payment.amount), Number(booking.totalAmount), 'VietQR uses authoritative discounted total');
      assert.ok(payment.qrUrl, 'VietQR URL');
    }
  } finally {
    if (booking) await request(`/bookings/${booking.id}/cancel`, { reason: 'Kiểm thử luồng nhiều dịch vụ local' });
  }
  const released = await request(`/schedules/slots/available?date=${date}&staffId=${worker.staffId}&serviceIds=${chosen.map(s => s.id).join(',')}`);
  assert.ok(released.staff.some(group => group.slots.some(item => item.slotId === slot.slotId)), 'cancellation releases the complete window');
}
console.log('PASS: local gateway, active services, single/add-ons/Combos, explicit worker, VietQR amount and full cancellation release.');
