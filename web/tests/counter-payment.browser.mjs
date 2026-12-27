import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { preview } from 'vite';

const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_CORE || 'playwright-core');

test('Cashier checks the booking before confirmation and only reports an actual cash receipt', async t => {
  const server = await preview({ build: { outDir: process.env.TEST_WEB_DIST || 'dist' },
    preview: { host: '127.0.0.1', port: 0, open: false } });
  t.after(() => server.httpServer.close());
  const base = server.resolvedUrls.local[0];
  const browser = await chromium.launch();
  t.after(() => browser.close());
  const page = await browser.newPage({ viewport: { width: 1366, height: 900 } });
  const user = { id: 'fixture', role: 'STAFF', fullName: 'Test Staff' };
  const booking = { id: 'test-booking', status: 'CONFIRMED', totalAmount: 150000,
    paymentStatus: 'UNPAID', items: [], petName: 'Mimi', customerName: 'Test Customer' };
  let mode = 'PENDING';
  const steps = [];
  await page.route('**/*', route => {
    const url = new URL(route.request().url());
    if (!url.pathname.startsWith('/api/v1/')) return url.href.startsWith(base) ? route.continue() : route.abort();
    const endpoint = url.pathname.slice('/api/v1/'.length);
    const reply = (data, status = 200) => route.fulfill({ status, json: { success: status === 200, data, message: 'QR đang chờ' },
      headers: { 'access-control-allow-origin': '*' } });
    if (route.request().method() === 'OPTIONS') return route.fulfill({ headers: {
      'access-control-allow-origin': '*', 'access-control-allow-methods': 'GET,POST,OPTIONS',
      'access-control-allow-headers': 'Authorization,Content-Type' } });
    if (endpoint === 'users/me') return reply(user);
    if (endpoint === 'bookings') return reply({ content: [booking], totalPages: 1 });
    if (endpoint.endsWith('/check-cash')) {
      steps.push('check');
      return reply(booking.totalAmount, mode === 'PENDING' ? 409 : 200);
    }
    if (endpoint.endsWith('/mark-paid')) {
      steps.push('record');
      return reply({ ...booking, paymentStatus: 'PAID', paymentMethod: mode });
    }
    return reply([]);
  });
  page.on('dialog', async dialog => { steps.push(dialog.type()); await dialog.accept(); });
  await page.addInitScript(account => {
    sessionStorage.setItem('accessToken', 'fixture');
    sessionStorage.setItem('user', JSON.stringify(account));
  }, user);
  await page.goto(base + 'dashboard');
  await page.locator('.pc-sidebar').getByRole('button', { name: 'Lịch hẹn', exact: true }).click();
  for (mode of ['PENDING', 'ONLINE', 'CASH']) {
    steps.length = 0;
    const reload = page.waitForResponse(r => r.request().method() === 'GET' &&
        new URL(r.url()).pathname.endsWith('/bookings') && steps.length > 0);
    await page.getByRole('button', { name: 'Thu tiền tại quầy' }).first().click();
    await reload;
    assert.deepEqual(steps, mode === 'PENDING' ? ['check', 'alert'] : mode === 'ONLINE'
      ? ['check', 'confirm', 'record', 'alert'] : ['check', 'confirm', 'record']);
    assert.equal(await page.getByText('Đã ghi nhận thanh toán tiền mặt.').count(), mode === 'CASH' ? 1 : 0);
  }
});
