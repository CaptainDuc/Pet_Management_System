// Browser-only fixtures: exercises the real wizard without creating appointments.
// Start Vite on 3002 and a dedicated headless Edge with CDP on 9224.
import assert from 'node:assert/strict';
import { readFile, mkdir, writeFile } from 'node:fs/promises';
import { setTimeout as delay } from 'node:timers/promises';

const base = process.argv.find(arg => /^https?:/.test(arg)) || 'http://localhost:3002';
const seed = await readFile('services/backend/src/main/resources/db/migration/V14__care_service_catalog.sql', 'utf8');
const migration = await readFile('services/backend/src/main/resources/db/migration/V35__hygiene_services_and_components.sql', 'utf8');
const id = number => `ca4e1000-0000-4000-8000-${String(number).padStart(12, '0')}`;
const services = [...(seed + migration).matchAll(/\('([^']+)', '([^']+)', '([^']+)', '([^']+)', (\d+), (\d+)(?:, true)?\)/g)]
  .map(([, id, categoryId, name, description, basePrice, durationMinutes]) => ({ id, categoryId, name, description, basePrice: Number(basePrice), durationMinutes: Number(durationMinutes), includedServiceIds: [] }))
  .filter(service => service.id !== id(3));
const coverage = migration.slice(migration.indexOf('FROM (VALUES'), migration.indexOf('AS coverage'));
for (const [, combo, component] of coverage.matchAll(/\((\d+),(\d+)\)/g)) {
  if (services.some(service => service.id === id(component))) services.find(s => s.id === id(combo)).includedServiceIds.push(id(component));
}
assert.equal(services.length, 15);
services.find(s => s.id === id(16)).durationMinutes = 75; // V39
for (const combo of services.filter(s => [id(15), id(16)].includes(s.id))) {
  combo.coveredServiceIds = combo.includedServiceIds;
  combo.includedServiceIds = combo.coveredServiceIds.filter(step => ![id(4), id(5)].includes(step)); // V40
}
const day = new Date(); day.setDate(day.getDate() + 1);
const date = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Ho_Chi_Minh' }).format(day);
const cdpBase = 'http://127.0.0.1:' + (process.env.PETCARE_CDP_PORT || '9224');
const page = await (await fetch(cdpBase+'/json/new?about:blank', { method: 'PUT' })).json();
const socket = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((resolve, reject) => { socket.onopen = resolve; socket.onerror = reject; });
let sequence = 0, submitted, attempts = 0;
const pending = new Map(), errors = [], slotRequests = [], promotions = [];
const cdp = (method, params = {}) => new Promise((resolve, reject) => {
  const requestId = ++sequence; pending.set(requestId, { resolve, reject }); socket.send(JSON.stringify({ id: requestId, method, params }));
});
socket.onmessage = async event => {
  const message = JSON.parse(event.data);
  if (message.id) { const task = pending.get(message.id); pending.delete(message.id); message.error ? task.reject(Error(message.error.message)) : task.resolve(message.result); }
  if (message.method === 'Runtime.exceptionThrown') errors.push(message.params.exceptionDetails.exception?.description || message.params.exceptionDetails.text);
  if (message.method !== 'Fetch.requestPaused') return;
  const { requestId, request } = message.params;
  const url = new URL(request.url);
  let data = [];
  let responseCode = 200, responseMessage;
  if (url.pathname.endsWith('/services/categories')) data = [{ id: services[0].categoryId, name: 'Chăm sóc cơ bản' }, { id: services.at(-1).categoryId, name: 'Combo chăm sóc' }];
  else if (url.pathname.endsWith('/services')) data = { content: services, totalPages: 1 };
  else if (url.pathname.endsWith('/reviews/public')) data = { summary: { count: 0, average: null }, recent: [] };
  else if (url.pathname.endsWith('/loyalty/discount')) data = { tier: 'BRONZE', discountPercent: 0 };
  else if (url.pathname.endsWith('/slots/available')) {
    slotRequests.push(url.searchParams);
    const selected = url.searchParams.get('serviceIds').split(',').map(id => services.find(s => s.id === id));
    const minutes = selected.reduce((sum, s) => sum + s.durationMinutes, 0);
    const startTime = `${date}T08:00:00+07:00`, endTime = new Date(Date.parse(startTime) + minutes * 60000).toISOString();
    data = { staff: ['A', 'A', 'B'].map((branchName, index) => ({ staffId: `worker-${index}`, staffName: `Nhân viên ${index + 1}`,
      slots: [{ slotId: `slot-${index}`, startTime, endTime, available: true, branchName }] })) };
  } else if (url.pathname.endsWith('/doctors/available')) data = [0, 1, 2].map(index => ({ staffId: `worker-${index}`, staffName: `Nhân viên ${index + 1}`, shiftStart: '08:00', shiftEnd: '16:30' }));
  else if (url.pathname.endsWith('/promotions/validate') && request.method === 'POST') {
    const amount = JSON.parse(request.postData).bookingTotal;
    promotions.push(amount);
    data = { valid: true, discountAmount: 20000, finalAmount: amount - 20000 };
  } else if (url.pathname.endsWith('/bookings') && request.method === 'POST') {
    submitted = JSON.parse(request.postData);
    if (++attempts === 1) { responseCode = 409; responseMessage = 'PET_ALREADY_BOOKED'; }
    else if (attempts === 2) { responseCode = 409; responseMessage = 'SLOT_CHANGED'; }
    else data = { id: 'browser-fixture', totalAmount: 190000 };
  }
  await cdp('Fetch.fulfillRequest', { requestId, responseCode, responseHeaders: [
    { name: 'Content-Type', value: 'application/json' }, { name: 'Access-Control-Allow-Origin', value: '*' },
    { name: 'Access-Control-Allow-Headers', value: '*' },
  ], body: Buffer.from(JSON.stringify({ data, message: responseMessage })).toString('base64') });
};
async function evaluate(expression) {
  const result = await cdp('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true });
  if (result.exceptionDetails) throw Error(result.exceptionDetails.exception?.description || result.exceptionDetails.text);
  return result.result.value;
}
async function waitFor(expression) {
  for (let i = 0; i < 100; i++) { if (await evaluate(`Boolean(${expression})`)) return; await delay(100); }
  throw Error(`Timed out: ${expression}`);
}
function serviceButton(number) {
  const name = services.find(service => service.id === id(number)).name;
  return `[...document.querySelectorAll('.pc-service-choice')].find(button => button.querySelector('strong').textContent === ${JSON.stringify(name)})`;
}
async function clickService(number) { await evaluate(`${serviceButton(number)}.click()`); await delay(100); }
async function input(selector, value) {
  await evaluate(`(()=>{const el=document.querySelector(${JSON.stringify(selector)});Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(el,${JSON.stringify(value)});el.dispatchEvent(new Event('input',{bubbles:true}));})()`); await delay(100);
}
try {
  await cdp('Page.enable'); await cdp('Runtime.enable');
  await cdp('Network.enable');
  await cdp('Network.setBlockedURLs', { urls: ['*://fonts.googleapis.com/*', '*://fonts.gstatic.com/*'] });
  await cdp('Fetch.enable', { patterns: [{ urlPattern: '*localhost:8000/api/*' }] });
  await cdp('Page.navigate', { url: base }); await waitFor('document.readyState === "complete"');
  await evaluate(`(async()=>{const {default:React}=await import('/node_modules/.vite/deps/react.js');const {default:client}=await import('/node_modules/.vite/deps/react-dom_client.js');const {default:Wizard}=await import('/src/components/BookingWizard.jsx');const root=document.createElement('div');document.body.replaceChildren(root);client.createRoot(root).render(React.createElement(Wizard,{pets:[{id:'pet',name:'Mimi',species:'CAT'}],services:${JSON.stringify(services)},visitDate:${JSON.stringify(date)},token:'browser-fixture',onClose:()=>{},onBooked:()=>{window.bookingSaved=true;}}));})()`);
  await waitFor('document.querySelectorAll(".pc-service-choice").length === 15');
  await clickService(9); await clickService(10);
  assert.match(await evaluate('document.querySelector(".pc-booking-selection").textContent'), /2 dịch vụ · 30 phút/);
  await clickService(15);
  assert.equal(await evaluate(`${serviceButton(9)}.disabled`), true);
  assert.equal(await evaluate(`${serviceButton(4)}.disabled && ${serviceButton(5)}.disabled`), true);
  for (const number of [15, 16]) {
    const steps = services.find(s => s.id === id(number)).includedServiceIds;
    const names = services.filter(s => steps.includes(s.id)).map(s => s.name);
    assert.equal(await evaluate(`${serviceButton(number)}.lastElementChild.textContent`), 'Bao gồm: ' + names.join(', '));
  }
  assert.equal(await evaluate('document.querySelectorAll(".pc-service-choice[aria-pressed=true]").length'), 1);
  await clickService(13);
  assert.match(await evaluate('document.querySelector(".pc-booking-selection").textContent'), /2 dịch vụ · 60 phút/);
  await mkdir('.impeccable/review', { recursive: true });
  for (const [width, height] of [[1440, 1000], [390, 844], [320, 760]]) {
    await cdp('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: false }); await delay(200);
    assert.equal(await evaluate('document.documentElement.scrollWidth <= innerWidth + 1'), true, `page overflow at ${width}`);
    assert.equal(await evaluate('[...document.querySelectorAll(".pc-booking-actions,.pc-choice-grid")].every(el=>el.scrollWidth<=el.clientWidth+1)'), true, `wizard overflow at ${width}`);
    const shot = await cdp('Page.captureScreenshot', { format: 'png' });
    await writeFile(`.impeccable/review/booking-multi-${width}.png`, Buffer.from(shot.data, 'base64'));
  }
  await evaluate('document.querySelector(".pc-form button[type=submit]").click()');
  await waitFor('document.querySelectorAll(".pc-slot-grid button").length === 2');
  assert.ok(slotRequests.some(query => query.get('serviceIds') === `${id(15)},${id(13)}` && query.get('petId') === 'pet'));
  await evaluate('document.querySelector(".pc-slot-grid button").click()');
  await waitFor('document.querySelectorAll(".pc-choice-grid button").length === 3');
  await evaluate('document.querySelector(".pc-form button[type=submit]").click()');
  await waitFor('document.querySelector("input[name=promotionCode]")');
  await input('input[name=promotionCode]', 'TEST20');
  await evaluate('[...document.querySelectorAll("button")].find(el=>el.textContent==="Áp dụng").click()');
  await waitFor('document.querySelector(".pc-summary-total").textContent.includes("190.000")');
  assert.deepEqual(promotions, [210000]);
  await evaluate('document.querySelector(".pc-form button[type=submit]").click()');
  for (const message of ['Bé đã có lịch hẹn trùng giờ', 'Ca làm việc đã thay đổi']) {
    await waitFor(`document.querySelector(".pc-slot-grid") && document.body.textContent.includes(${JSON.stringify(message)})`);
    await evaluate('document.querySelector(".pc-slot-grid button").click()');
    await waitFor('document.querySelectorAll(".pc-choice-grid button").length === 3');
    await evaluate('document.querySelector(".pc-form button[type=submit]").click()');
    await waitFor('document.querySelector("input[name=promotionCode]")');
    await evaluate('document.querySelector(".pc-form button[type=submit]").click()');
  }
  await waitFor('window.bookingSaved');
  assert.equal(submitted.schedulingMode, 'SEQUENTIAL');
  assert.deepEqual(submitted.items.map(item => item.serviceId), [id(15), id(13)]);
  assert.ok(submitted.items.every(item => item.preferredStaffId === null));
  assert.ok(submitted.items.every(item => Date.parse(item.slotStart) === Date.parse(`${date}T08:00:00+07:00`) && item.resourceId === null));
  assert.deepEqual(errors, []);
  console.log('PASS: multi-select, Combo replacement, totals, mobile layout, location grouping, promotion and multi-item payload.');
} finally { socket.close(); await fetch(cdpBase+'/json/close/'+page.id); }
