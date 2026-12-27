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
