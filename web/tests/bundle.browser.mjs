// Run after "npm run build" in web. No API, database or user credentials required.
import { preview } from 'vite';
import { createRequire } from 'node:module';
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { basename } from 'node:path';
import { stat } from 'node:fs/promises';

const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_CORE || 'playwright-core');
test('Production pages load only the required role and feature chunks', async t => {
  const server = await preview({preview:{host:'127.0.0.1',port:0,open:false}});
  t.after(() => server.httpServer.close());
  const browser = await chromium.launch();
  t.after(() => browser.close());
  const base = server.resolvedUrls.local[0];
  const cases = [
    ['/', null, 'header', null],
    ['/login', null, '#login-email', 'LoginPage'],
    ['/dashboard?tab=ai-operations', 'OWNER', '.pc-ops h2', 'AiOperations'],
    ['/dashboard?tab=ai-operations', 'ADMIN', '.pc-ops h2', 'AiOperations'],
    ['/dashboard?tab=pets', 'CUSTOMER', '.pc-main', 'CustomerDashboard'],
    ['/dashboard', 'VETERINARIAN', '.pc-main', 'CareDashboard'],
    ['/dashboard', 'STAFF', '.pc-main', 'StaffDashboard'],
  ];
  for (const [path, role, selector, expected] of cases) {
    const page = await browser.newPage({locale:'vi-VN'});
    const files = new Set();
    const errors = [];
    const user = {id:'fixture',fullName:'Test',role,roles:[role]};
    page.on('pageerror', e => errors.push(e.message));
    await page.route('**/*', async route => {
      const url = new URL(route.request().url());
      if (url.pathname.includes('/api/v1/')) {
        const name = url.pathname.split('/api/v1/')[1];
        const data = name === 'users/me' ? user : name === 'ai/operations' ?
          {measuredAt:new Date(),monitoringSince:new Date(),daily:[],backendHttp:{calls:0},recommendationEngine:{calls:0}} :
          name === 'reviews/public' ? {summary:{count:0,average:null},recent:[]} :
          name.includes('notifications') ? {count:0} : [];
        return route.fulfill({json:{success:true,data},headers:{'access-control-allow-origin':'*'}});
      }
      if (!url.href.startsWith(base)) return route.abort();
      if (url.pathname.endsWith('.js')) files.add(basename(url.pathname));
      return route.continue();
    });
    if (role) await page.addInitScript(user => {
      sessionStorage.setItem('user',JSON.stringify(user));
      sessionStorage.setItem('accessToken','fixture');
    },user);
    await page.goto(base + path.slice(1));
    await page.locator(selector).first().waitFor({timeout:12000});
    await page.waitForLoadState('networkidle');
    const chunks = [...files].map(file => file.split('-')[0]);
    const dashboards = chunks.filter(c => /Dashboard$|^AiOperations$|^AdminConsole$|^BookingChat$|^Shop$/.test(c));
    if (expected) assert.ok(chunks.includes(expected), [path,role,chunks].join(' '));
    assert.deepEqual(dashboards, role ? [expected] : [], [path,role,chunks].join(' '));
    const sizes = await Promise.all([...files].map(async file => (await stat('dist/assets/'+file)).size));
    console.log(role || path, sizes.length, 'files, JS bytes', sizes.reduce((n,x)=>n+x,0));
    assert.deepEqual(errors,[]);
    await page.close();
  }
});


test('Customer invoice is not clipped by the modal when printing', async t => {
  const server = await preview({preview:{host:'127.0.0.1',port:0,open:false}});
  t.after(() => server.httpServer.close());
  const browser = await chromium.launch();
  t.after(() => browser.close());
  const page = await browser.newPage({viewport:{width:1280,height:600}});
  const base = server.resolvedUrls.local[0];
  const user = {id:'fixture',fullName:'Test',role:'CUSTOMER',roles:['CUSTOMER']};
  const invoice = {
    id:'example',invoiceNumber:'INV-TEST',status:'PAID',issuedAt:'2026-12-28T01:00:00Z',totalAmount:130000,
    items:[...Array.from({length:15}, () => ({description:'Dịch vụ',quantity:1,subtotal:10000})),
      {description:'Ưu đãi',quantity:1,subtotal:-20000}],
    payment:{paidAmount:130000,remainingAmount:0,refundedAmount:0},
  };
  await page.route('**/*', route => {
    const url = new URL(route.request().url());
    if (url.pathname.startsWith('/api/v1/')) {
      const name = url.pathname.slice('/api/v1/'.length);
      const data = name === 'users/me' ? user : name === 'invoices' ? {content:[invoice],totalPages:1}
        : name === 'invoices/example' ? invoice : name.includes('notifications') ? {count:0} : [];
      return route.fulfill({json:{success:true,data},headers:{'access-control-allow-origin':'*'}});
    }
    return url.href.startsWith(base) ? route.continue() : route.abort();
  });
  await page.addInitScript(user => {
    sessionStorage.setItem('user',JSON.stringify(user));
    sessionStorage.setItem('accessToken','fixture');
  },user);
  await page.goto(base+'dashboard');
  await page.locator('.pc-sidebar .pc-nav button').filter({hasText:'Hóa đơn'}).first().click({timeout:15000});
  await page.getByRole('button',{name:'Xem hóa đơn INV-TEST'}).click({timeout:15000});
  await page.emulateMedia({media:'print'});
  const invoiceBody = page.locator('.pc-invoice-print');
  await invoiceBody.waitFor();
  assert.match(await invoiceBody.innerText(),/Ưu đãi/);
  assert.match(await invoiceBody.innerText(),/130.000/);
  assert.equal(await invoiceBody.locator('button').isVisible(),false);
  assert.ok(await invoiceBody.evaluate(node => {
    for (let el=node.parentElement; el && el !== document.body; el=el.parentElement) {
      const style = getComputedStyle(el);
      if (style.position === 'fixed' || (style.overflowY !== 'visible' && el.scrollHeight > el.clientHeight)) return false;
    }
    return true;
  }));
});
