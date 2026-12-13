// Kiểm tra đến bước xem lại, không gửi yêu cầu tạo lịch.
const { tab, nodes, click, tap, wait, find, capture, run, has, pass, swipe } = require('./check-mobile-android.cjs');
const assert = require('node:assert/strict');

async function main() {
  const petName = process.env.PETCARE_TEST_PET || 'Milo';
  const service = 'Cạo lông vệ sinh';
  await tab('Đặt lịch', 'Dịch vụ');
  // Tiêu đề bước 2 trùng chữ trên nút đi tiếp của bước 1.
  let current = nodes();
  for (let i = 0; i < 2 && !has(current, 'Dịch vụ cơ bản'); i++) {
    run('shell', 'input', 'keyevent', '4');
    current = nodes();
  }
  const pet = current.find(i => i.class === 'android.widget.RadioButton' && i['content-desc'].split(',')[0] === petName);
  assert.ok(pet, 'Không tìm thấy hồ sơ ' + petName);
  if (pet.checked !== 'true') tap(pet);
  const choice = find(service).find(i => i.class === 'android.widget.CheckBox' && i['content-desc'].startsWith(service + ','));
  assert.ok(choice, 'Không tìm thấy dịch vụ');
  if (choice.checked !== 'true') tap(choice);
  click('Chọn ngày và giờ');
  const step = await wait('Xem xác nhận');
  const day = new Intl.DateTimeFormat('en-GB', {timeZone:'Asia/Ho_Chi_Minh',day:'2-digit',month:'2-digit'})
    .format(new Date(Date.now() + 86400000));
  click(day, step);
  const isTime = i => i.class === 'android.widget.RadioButton' && /^\d{2}:\d{2}/.test(i['content-desc']);
  const slots = nodes();
  const slot = slots.find(isTime);
  assert.ok(slot, 'Cần có ít nhất một giờ trống ngày mai');
  tap(slot);
  find('Người phụ trách chăm sóc (tùy chọn)');
  capture('booking-step-2');
  click('Xem xác nhận');
  await wait('Xác nhận đặt lịch');
  capture('booking-step-3');
  run('shell', 'input', 'keyevent', '4');
  let restored = await wait('Xem xác nhận');
  for (let i = 0; i < 3 && !restored.some(item => isTime(item) && item.checked === 'true'); i++) {
    swipe(false);
    restored = nodes();
  }
  assert.ok(restored.some(i => isTime(i) && i.checked === 'true' && i['content-desc'] === slot['content-desc']),
    'Nút quay lại phải giữ đúng giờ đã chọn');
  pass('Đặt lịch Android qua ba bước, quay lại giữ đúng giờ và không tạo lịch.');
  await tab('Tổng quan', 'Xin chào');
}
main().catch(error => { capture('booking-failure'); console.error(error.message); process.exitCode=1; });
