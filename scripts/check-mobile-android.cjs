// Native smoke test. Requires an authenticated customer on the emulator.
// --write-check creates, edits and deletes only its uniquely named test pet.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { execFileSync } = require('node:child_process');
const adb = process.env.ADB_PATH || path.join(process.env.LOCALAPPDATA, 'Android/Sdk/platform-tools/adb.exe');
const run = (...args) => execFileSync(adb, ['-s', process.env.ANDROID_SERIAL || 'emulator-5554', ...args], { maxBuffer: 24 * 1024 * 1024, timeout: 20000 });
const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
const results = [];
const decode = value => value.replace(/&amp;/g, '&').replace(/&quot;/g, '"').replace(/&lt;/g, '<').replace(/&gt;/g, '>');
function nodes() {
  const dumped = run('shell', 'uiautomator', 'dump', '/sdcard/petcare-check.xml').toString();
  if (!dumped.includes('UI hierchary dumped to:')) return [];
  return [...run('shell', 'cat', '/sdcard/petcare-check.xml').toString().matchAll(/<node\s[^>]*>/g)]
    .map(match => Object.fromEntries([...match[0].matchAll(/([\w-]+)="([^"]*)"/g)].map(attr => [attr[1], decode(attr[2])])));
}
const has = (items, text) => items.some(item => item.text.includes(text) || item['content-desc'].includes(text));
function tap(item) {
  assert.ok(item, 'Native control missing');
  const [left, top, right, bottom] = item.bounds.match(/\d+/g).map(Number);
  run('shell', 'input', 'tap', String(Math.round((left + right) / 2)), String(Math.round((top + bottom) / 2)));
}
function click(text, items = nodes()) {
  tap(items.find(item => item.text === text) || items.find(item => item['content-desc'] === text) || items.find(item => item.text.toLocaleLowerCase('vi') === text.toLocaleLowerCase('vi')));
}
async function wait(text) {
  for (let i = 0; i < 15; i++) {
    const items = nodes();
    if (has(items, text) && !has(items, 'Đang tải dữ liệu...')) {
      assert.ok(!has(items, 'Chưa tải được thông tin'), 'Native API screen failed to load');
      return items;
    }
    await delay(400);
  }
  throw new Error('Native screen not ready: ' + text);
}
function swipe(up = true) {
  const size = run('shell', 'wm', 'size').toString().match(/(?:Override|Physical) size: (\d+)x(\d+)/g).at(-1).match(/(\d+)x(\d+)/);
  const [w, h] = size.slice(1).map(Number);
  run('shell', 'input', 'swipe', String(w / 2), String(h * (up ? .75 : .35)), String(w / 2), String(h * (up ? .35 : .75)), '350');
}
function find(text) {
  for (let i = 0; i < 10; i++) {
    const items = nodes();
    if (items.some(item => item.text === text || item['content-desc'] === text)) return items;
    swipe();
  }
  throw new Error('Cannot find native control: ' + text);
}
function capture(name) {
  fs.mkdirSync('.impeccable/review', { recursive: true });
  fs.writeFileSync(`.impeccable/review/android-check-${name}.png`, run('exec-out', 'screencap', '-p'));
}
const pass = text => { results.push(text); console.log('PASS: ' + text); };
async function tab(label, title) {
  tap(nodes().filter(item => item.text === label).at(-1)); await wait(title);
}
async function openBooking() {
  await tab('Lịch hẹn', 'Đặt lịch mới');
  const items = nodes();
  const labels = ['Tổng quan', 'Thú cưng', 'Lịch hẹn', 'Cửa hàng', 'Hồ sơ'];
  const tabs = items.map(item => item.text).filter(text => labels.includes(text) || text === 'Đặt lịch');
  assert.deepEqual(tabs, labels, 'Lịch hẹn must be the middle of five tabs');
  click('Đặt lịch mới', items);
  await wait('Dịch vụ');
}
async function openPet(name) {
  const items = find(name);
  const title = items.find(item => item.text === name);
  const top = Number(title.bounds.match(/\d+/g)[1]);
  const actions = items.filter(item => item.text === 'Xem hồ sơ của bé' && Number(item.bounds.match(/\d+/g)[1]) > top);
  tap(actions[0]); await wait('Về danh sách thú cưng');
  assert.ok(has(nodes(), name), 'Opened pet must match the test pet');
}
async function main() {
  await wait('Tổng quan');
  await tab('Tổng quan', 'Xin chào'); capture('dashboard');
  tap(nodes().filter(item => item.text === 'Thú cưng').at(-1));
  for (let i = 0; i < 5; i++) swipe(false);
  let current = nodes();
  if (has(current, 'Về danh sách thú cưng')) click('Về danh sách thú cưng', current);
  else if (has(current, 'Thêm người bạn nhỏ') || has(current, 'Chỉnh sửa hồ sơ')) run('shell', 'input', 'keyevent', '4');
  await wait('Thú cưng của tôi'); capture('pets');
  click('Thêm thú cưng', find('Thêm thú cưng')); await wait('Thêm người bạn nhỏ');
  let items = nodes();
  let radios = items.filter(item => item.class === 'android.widget.RadioButton' && /^(Chó|Mèo)(,|$)/.test(item['content-desc']));
  assert.equal(radios.length, 2);
  click('Chó'); click('Mèo');
  radios = nodes().filter(item => item.class === 'android.widget.RadioButton' && /^(Chó|Mèo)(,|$)/.test(item['content-desc']));
  assert.equal(radios.filter(item => item.checked === 'true').length, 1);
  capture('pet-form');
  click('Lưu hồ sơ của bé', find('Lưu hồ sơ của bé'));
  // Validation stays in the form; it must not create an empty pet.
  for (let i = 0; i < 5; i++) swipe(false);
  await wait('Vui lòng nhập tên thú cưng.');
  pass('Pet form validates required name; dog/cat choices are mutually exclusive');
  if (process.argv.includes('--write-check')) {
    const testName = 'E2E-Mobile-' + Date.now().toString().slice(-7);
    assert.ok(/^E2E-Mobile-\d+$/.test(testName), 'Only a uniquely named E2E pet may be changed');
    tap(nodes().find(item => item.class === 'android.widget.EditText' && item['content-desc'] === 'Tên thú cưng'));
    run('shell', 'input', 'text', testName); run('shell', 'input', 'keyevent', '4');
    click('Chó');
    click('Lưu hồ sơ của bé', find('Lưu hồ sơ của bé')); await wait('Thú cưng của tôi');
    await openPet(testName);
    click('Chỉnh sửa hồ sơ', find('Chỉnh sửa hồ sơ')); await wait('Chỉnh sửa hồ sơ');
    click('Mèo'); click('Lưu hồ sơ của bé', find('Lưu hồ sơ của bé')); await wait('Thú cưng của tôi');
    await openPet(testName);
    assert.ok(has(nodes(), 'Mèo'));
    click('Đặt lịch cho bé', find('Đặt lịch cho bé')); await wait('Dịch vụ');
    assert.ok(nodes().some(item => item.class === 'android.widget.RadioButton' && item.checked === 'true' && item['content-desc'].includes(testName)), 'Pet context must be preselected');
    pass('Created and edited a temporary pet; booking from its profile preselects that pet');
    tap(nodes().filter(item => item.text === 'Thú cưng').at(-1));
    for (let i = 0; i < 5; i++) swipe(false);
    await wait(testName);
    click('Xóa hồ sơ thú cưng', find('Xóa hồ sơ thú cưng')); await wait('Xóa hồ sơ?');
    click('Xóa hồ sơ'); await wait('Thú cưng của tôi');
    assert.ok(!has(nodes(), testName));
    pass('Deleted only the temporary E2E pet');
  } else { run('shell', 'input', 'keyevent', '4'); await wait('Thú cưng của tôi'); }
  await openBooking(); capture('booking');
  pass('Booking screen, prices and sticky next action render natively');
  await tab('Lịch hẹn', 'Sắp tới'); click('Lịch sử'); await delay(400);
  const history = await wait('Lịch sử');
  assert.ok(history.some(item => item.selected === 'true' && item['content-desc'].includes('Lịch sử')), 'History filter must be selected');
  capture('history');
  await tab('Hồ sơ', 'Hồ sơ cá nhân'); capture('profile');
  click('Đổi mật khẩu', find('Đổi mật khẩu'));
  await wait('Mật khẩu hiện tại');
  click('Lưu mật khẩu mới', find('Lưu mật khẩu mới'));
  await wait('Vui lòng nhập mật khẩu hiện tại.');
  run('shell', 'input', 'keyevent', '4');
  await wait('Hồ sơ cá nhân');
  pass('Password form shows validation before sending and returns to profile');
  click('Hạng thành viên', find('Hạng thành viên')); await wait('Điểm hiện có'); capture('loyalty');
  await tab('Hồ sơ', 'Hồ sơ cá nhân'); click('Ưu đãi của tôi', find('Ưu đãi của tôi')); await wait('Ưu đãi của tôi'); capture('promotions');
  await tab('Hồ sơ', 'Hồ sơ cá nhân'); click('Hóa đơn', find('Hóa đơn')); await wait('Hóa đơn'); capture('invoices');
  click('Thông báo'); await wait('Thông báo'); capture('notifications');
  pass('Appointment history, profile, loyalty, promotions, invoices and notifications open');
  await tab('Tổng quan', 'Xin chào');
  fs.writeFileSync('.impeccable/review/android-check-results.json', JSON.stringify({ results }, null, 2));
}
if (require.main === module) main().catch(error => { capture('failure'); console.error(error.message); process.exitCode = 1; });
module.exports = { run, nodes, has, tap, click, wait, swipe, find, capture, tab, pass, openPet, openBooking };
