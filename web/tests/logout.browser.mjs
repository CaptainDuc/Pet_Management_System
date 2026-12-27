// Run against the production build with node --test tests/logout.browser.mjs.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { preview } from 'vite';

const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_CORE || 'playwright-core');

test('Logout removes private forms, tokens and per-user storage before returning through history', async t => {
  const server = await preview({ build: { outDir: process.env.TEST_WEB_DIST || 'dist' },
    preview: { host: '127.0.0.1', port: 0, open: false } });
  t.after(() => server.httpServer.close());
  const base = server.resolvedUrls.local[0];
  const browser = await chromium.launch({ ignoreDefaultArgs: ['--disable-back-forward-cache'] });
  t.after(() => browser.close());
  for (const role of ['ADMIN', 'CUSTOMER', 'STAFF']) {
    const user = { id: 'fixture', role, fullName: 'Test Account', phone: '0900001234' };
    const context = await browser.newContext({ viewport: { width: 1366, height: 900 } });
    const page = await context.newPage();
    let logoutRequest;
    await context.route('**/*', route => {
      const url = new URL(route.request().url());
      if (!url.pathname.startsWith('/api/v1/')) return url.href.startsWith(base) ? route.continue() : route.abort();
      const endpoint = url.pathname.slice('/api/v1/'.length);
      if (route.request().method() === 'OPTIONS') return route.fulfill({ headers: {
        'access-control-allow-origin': '*', 'access-control-allow-methods': 'GET,POST,OPTIONS',
        'access-control-allow-headers': 'Authorization,Content-Type' } });
      if (endpoint === 'auth/logout') logoutRequest = route.request();
      const data = endpoint === 'users/me' ? user : endpoint === 'reviews/public' ? { summary: { count: 0 } } :
        ['services', 'pets', 'bookings'].includes(endpoint) ? { content: [], totalPages: 1 } : [];
      return route.fulfill({ json: { success: true, data }, headers: { 'access-control-allow-origin': '*' } });
    });
    if (role === 'ADMIN') {
      for (const path of ['admin', 'admin/', 'admin/profile']) {
        await page.goto(base + path);
        await page.locator('main input').first().fill('private@example.invalid');
        await page.evaluate(() => window.dispatchEvent(new PageTransitionEvent('pagehide', { persisted: true })));
        assert.equal(await page.locator('main input').count(), 0, path);
      }
    }
    await page.goto(base + 'login');
    await page.evaluate(account => {
      const storage = account.role === 'CUSTOMER' ? sessionStorage : localStorage;
      storage.setItem('accessToken', 'fixture');
      storage.setItem('refreshToken', 'fixture-refresh');
      storage.setItem('user', JSON.stringify(account));
      for (const prefix of ['petcare.bookingChat', 'petcare.chatDisplayed', 'petcare.chatFeedback', 'shop.cart']) {
        sessionStorage.setItem(prefix + '.fixture', '{}');
      }
      sessionStorage.setItem('unrelated', 'keep');
    }, user);
    await page.goto(base + (role === 'ADMIN' ? 'admin' : 'dashboard'));
    if (role === 'ADMIN') {
      await page.getByText('My Profile', { exact: true }).first().click();
      await page.locator('input[value="0900001234"]').waitFor();
      const otherTab = await context.newPage();
      await otherTab.goto(base + 'admin');
      await otherTab.evaluate(() => {
        localStorage.setItem('accessToken', 'rotated');
        localStorage.setItem('refreshToken', 'rotated-refresh');
      });
      await otherTab.close();
      await page.getByRole('button', { name: 'Logout', exact: true }).click();
    } else {
      if (role === 'CUSTOMER') {
        await page.locator('.pc-sidebar .pc-user').click();
        await page.locator('input[value="0900001234"]').waitFor();
        // Deterministic coverage even when the headless browser disables bfcache.
        await page.evaluate(() => window.dispatchEvent(new PageTransitionEvent('pagehide', { persisted: true })));
        assert.equal(await page.locator('input[value="0900001234"]').count(), 0);
        await page.reload();
      }
      await page.locator('.pc-sidebar').getByRole('button', { name: 'Đăng xuất' }).click();
    }
    await page.waitForURL(role === 'CUSTOMER' ? base : base + 'login');
    await page.waitForFunction(() => !localStorage.accessToken && !sessionStorage.accessToken);
    const expected = role === 'ADMIN' ? 'rotated' : 'fixture';
    assert.equal(logoutRequest.headers().authorization, 'Bearer ' + expected);
    assert.equal(logoutRequest.postDataJSON().refreshToken, expected + '-refresh');
    assert.deepEqual(await page.evaluate(() => Object.keys(sessionStorage)), ['unrelated']);
    assert.equal(await page.evaluate(() => localStorage.refreshToken || localStorage.user || null), null);
    await page.goBack();
    assert.equal(await page.locator('input[value="0900001234"]').count(), 0);
    assert.equal(await page.getByText(user.fullName, { exact: true }).count(), 0);
    await context.close();
  }
});
