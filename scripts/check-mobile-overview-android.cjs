// Read-only native check: overview service shortcuts must preselect the real service.
const assert = require('node:assert/strict');
const d = require('./check-mobile-android.cjs');

async function main() {
  await d.wait('Xin chào');
  d.capture('overview-style');
  d.find('Dịch vụ chăm sóc');
  const items = d.find('Cạo lông vệ sinh');
  d.capture('overview-services');
  d.click('Cạo lông vệ sinh', items);
  await d.wait('Dịch vụ');
  const selected = d.find('Cạo lông vệ sinh');
  assert.ok(selected.some(item => item.class === 'android.widget.CheckBox' && item.checked === 'true' && item['content-desc'].includes('Cạo lông vệ sinh')),
    'Overview shortcut must select the service it names');
  d.capture('overview-service-selected');
  assert.ok(d.has(selected, 'Chọn ngày và giờ'));
  const pet = selected.find(item => item.class === 'android.widget.RadioButton');
  assert.ok(pet, 'Chưa có hồ sơ thú cưng');
  if (pet.checked !== 'true') d.tap(pet);
  d.click('Chọn ngày và giờ');
  await d.wait('Xem xác nhận');
  d.tap(d.nodes().filter(item => item.text === 'Tổng quan').at(-1));
  d.find('Dịch vụ chăm sóc');
  d.click('Xem tất cả dịch vụ chăm sóc');
  const restarted = await d.wait('Chọn ngày và giờ');
  assert.ok(d.has(restarted, 'Bước 1 trên 3'), 'View all services must return to service selection, including from a saved later step');
  d.capture('overview-service-selected');
  d.tap(d.nodes().filter(item => item.text === 'Tổng quan').at(-1));
  for (let i = 0; i < 6; i++) d.swipe(false);
  await d.wait('Xin chào');
  d.capture('overview-style');
  d.pass('Native overview service shortcut preselects the named catalog service, returns to step 1, and preserves phone navigation');
}
main().catch(error => { d.capture('overview-failure'); console.error(error.message); process.exitCode = 1; });
