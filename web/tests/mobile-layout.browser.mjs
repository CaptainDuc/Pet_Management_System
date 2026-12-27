import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { preview } from 'vite';

const { chromium, webkit } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_CORE || 'playwright-core');

test('Mobile navigation, admin forms and call button stay reachable', async t => {
  const server = await preview({ build: { outDir: process.env.TEST_WEB_DIST || 'dist' },
    preview: { host: '127.0.0.1', port: 0, open: false } });
  t.after(() => server.httpServer.close());
  const base = server.resolvedUrls.local[0];
  for (const engine of [chromium, webkit]) {
    const browser = await engine.launch();
    try {
      const page = await browser.newPage({ viewport: { width: 375, height: 667 }, isMobile: true, hasTouch: true });
      const admin = { id: 'fixture', role: 'ADMIN', fullName: 'Test Admin' };
      await page.route('**/*', route => {
        const url = route.request().url();
        if (url.includes('/api/v1/')) {
          const data = url.includes('/reviews/public') ? { summary: { count: 0 } }
            : url.includes('/users/me') ? admin : url.includes('/users?') ? { content: [], totalPages: 1 } : [];
          return route.fulfill({ json: { success: true, data } });
        }
        return url.startsWith(base) ? route.continue() : route.abort();
      });
      await page.goto(base);
      assert.match(await page.locator('meta[name=viewport]').getAttribute('content'), /viewport-fit=cover/);
      const phone = page.getByRole('link', { name: 'Gọi PetCare Studio', exact: true });
      await phone.click({ trial: true });
      // Hover scales the button by 5% during the trial click.
      assert.ok(await phone.evaluate(link => parseFloat(getComputedStyle(link).bottom) >= 20
        && link.getBoundingClientRect().bottom <= innerHeight - 18));
      for (const [width, height] of [[320, 568], [375, 667], [812, 375], [1366, 768]]) {
        await page.setViewportSize({ width, height });
        await page.goto(base + 'admin');
        const submit = page.locator('main form button[type=submit]');
        await submit.last().waitFor();
        assert.equal(await submit.count(), 2);
        assert.equal(await page.locator('main form input[type=password]').first().inputValue(), '');
        await page.waitForFunction(expected => innerWidth === expected, width, { timeout: 5000 });
        const size = await page.evaluate(() => [document.documentElement.scrollWidth, innerWidth]);
        assert.ok(size[0] <= size[1] + 1,
          engine.name() + ' page overflow at ' + width + ' ' + JSON.stringify(size));
        for (const button of await submit.all()) {
          await button.click({ trial: true });
          const rect = await button.boundingBox();
          assert.ok(rect.width >= 160 && rect.x >= 0 && rect.x + rect.width <= width + 1,
            engine.name() + ' at ' + width + ' ' + JSON.stringify(rect));
          if (width < 1280) assert.ok(rect.height >= 44);
        }
        if (process.env.TEST_SCREENSHOTS && width === 375) {
          await page.evaluate(() => window.scrollTo(0, 0));
          await page.screenshot({ fullPage: true, path: process.env.TEST_SCREENSHOTS + '/admin-' + engine.name() + '.png' });
        }
      }
      await page.setViewportSize({ width: 375, height: 568 });
      await page.evaluate(user => {
        localStorage.setItem('accessToken', 'fixture');
        localStorage.setItem('user', JSON.stringify(user));
      }, admin);
      await page.goto(base + 'dashboard');
      await page.getByRole('button', { name: 'Mở menu làm việc' }).click();
      await page.getByRole('button', { name: 'Khuyến mãi', exact: true }).click();
      await page.getByRole('button', { name: 'Tạo mã khuyến mãi' }).click();
      const save = page.getByRole('button', { name: 'Tạo mã voucher' });
      await save.click({ trial: true });
      assert.ok(await save.evaluate(button => {
        const rect = button.getBoundingClientRect();
        return rect.top >= 0 && rect.bottom <= innerHeight && rect.right <= innerWidth;
      }));
    } finally {
      await browser.close();
    }
  }
});
