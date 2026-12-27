// From web/, run with Node and an existing Playwright installation (or set PLAYWRIGHT_CORE).
// With no PETCARE_TEST_BACKEND, every API is intercepted. Live mode requires a disposable
// loopback backend, a fresh synthetic customer with Mimi and the step 2.8 test catalog.
import { createRequire } from 'node:module';
import { mkdir } from 'node:fs/promises';
import assert from 'node:assert/strict';
import { setTimeout as delay } from 'node:timers/promises';
import { after, test } from 'node:test';
import { createServer } from 'vite';

const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_CORE || 'playwright-core');
const api = process.env.PETCARE_TEST_BACKEND;
const output = '../logs/run44/browser';
const chat = '/ai/booking-chat';
const question = 'Gợi ý dưỡng mượt, 300k, 90 phút';
const short = 'Thời gian thực hiện ngắn';
const confirmed = 'Đã ghi nhận phản hồi của bạn.';
const browser = await chromium.launch();
const server = await createServer({
  server: { host: '127.0.0.1', port: 0 },
  define: { 'import.meta.env.VITE_API_URL': '"/api/v1"', 'import.meta.env.VITE_NOTIFICATION_URL': '"/api/v1"' },
});
await server.listen();
after(async () => { await browser.close(); await server.close(); });
const url = server.resolvedUrls.local[0] + 'dashboard?tab=ai-chat';
const ok = (route, data, status = 200, message = 'Success') =>
  route.fulfill({ status, json: { status, success: status < 400, message, data, timestamp: new Date().toISOString() } });
const fail = (route, status, message) => ok(route, undefined, status, message);
const button = (page, name) => page.getByRole('button', { name, exact: true });
const message = async (page, text) => {
  const field = page.locator('.pc-chat textarea');
  await field.fill(text);
  await field.press('Enter');
};
const titles = page => page.locator('.pc-plan h3').allTextContents();
const chatReady = page => page.locator('.pc-chat [role=log][aria-busy=false] p').first().waitFor();
const toggle = page => page.locator('.pc-feedback-toggle');
const selectB = page => button(page.getByRole('article', { name: 'Gói siêu tốc' }), 'Chọn phương án');
const waitFor = async predicate => {
  for (let i = 0; i < 100; i++) {
    if (await predicate()) return;
    await delay(50);
  }
  assert.fail('Expected state was not reached: ' + predicate);
};

async function viewport(page, width, height, filename) {
  await page.setViewportSize({ width, height });
  await page.evaluate(() => document.fonts.ready);
  await page.waitForTimeout(100);
  const problems = await page.evaluate(() => {
    const log = document.querySelector('.pc-chat [role=log]');
    const field = document.querySelector('.pc-chat textarea').getBoundingClientRect();
    const bad = [...document.querySelectorAll('html, .pc-chat, .pc-chat [role=log], .pc-plan, .pc-feedback, .pc-plan h3')]
      .filter(node => node.scrollWidth > node.clientWidth + 1).map(node => node.className || node.tagName);
    if (log.getBoundingClientRect().bottom > field.top || field.bottom > innerHeight) bad.push('composer');
    const nav = document.querySelector('.pc-mobile-nav')?.getBoundingClientRect();
    if ((nav?.height && nav.top < field.bottom) || !document.elementFromPoint(field.x + 15, field.bottom - 5)?.matches('textarea')) bad.push('covered');
    return bad;
  });
  assert.deepEqual(problems, [], 'layout at ' + width);
  if (filename) await page.screenshot({ path: output + '/' + filename + '.png' });
}

async function open(t, session, handle) {
  const page = await browser.newPage({ viewport: { width: 1440, height: 900 }, locale: 'vi-VN', reducedMotion: 'reduce' });
  page.setDefaultTimeout(6000);
  // The first Vite navigation can include dependency optimization on a cold test machine.
  page.setDefaultNavigationTimeout(25000);
  const errors = [];
  const calls = [];
  page.on('pageerror', error => errors.push(error.message));
  page.on('console', msg => {
    if (['error', 'warning'].includes(msg.type()) && !msg.text().includes('Failed to load resource')) errors.push(msg.text());
  });
  page.on('request', req => {
    const path = new URL(req.url()).pathname;
    if (path.startsWith('/api/v1/ai/')) calls.push({ path: path.slice(7), body: req.postDataJSON(), method: req.method() });
  });
  t.after(async () => { await page.close(); assert.deepEqual(errors, []); });
  await page.addInitScript(({ user, accessToken, refreshToken }) => {
    if (sessionStorage.user) return;
    sessionStorage.setItem('accessToken', accessToken);
    sessionStorage.setItem('user', JSON.stringify(user));
    if (refreshToken) sessionStorage.setItem('refreshToken', refreshToken);
  }, session);
  await page.route('**/api/v1/**', async route => {
    const req = route.request();
    const path = new URL(req.url()).pathname.slice(7);
    if (path.startsWith('/notifications/')) return ok(route, { count: 0 });
    await handle(route, path, req.postDataJSON());
  });
  return { page, calls, events: () => calls.filter(c => c.path.endsWith('/events')),
    feedback: () => calls.filter(c => c.path.endsWith('/feedback')) };
}

if (api) test('Spring + FastAPI · cold start → PLAN → feedback → adaptive → priorities → pending', async t => {
  assert.match(api, /^http:\/\/127\.0\.0\.1:\d+$/);
  const email = process.env.PETCARE_TEST_LOGIN;
  assert.match(email, /@example\.test$/);
  const login = await fetch(api + '/api/v1/auth/login', { method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email, password: process.env.PETCARE_TEST_PASSWORD }) });
  assert.equal(login.status, 200);
  await mkdir(output, { recursive: true });
  const responses = [];
  let offline = false;
  const { page, calls, events, feedback } = await open(t, (await login.json()).data, async (route, path) => {
    if (offline && path.endsWith('/feedback')) return fail(route, 503, 'FEEDBACK_UNAVAILABLE');
    const req = route.request();
    const target = new URL(req.url());
    const response = await route.fetch({ url: api + target.pathname + target.search });
    responses.push({ path, status: response.status(), data: (await response.json()).data });
    await route.fulfill({ response });
  });
  await page.goto(url);
  await chatReady(page);
  await message(page, question);
  await selectB(page).waitFor();
  await waitFor(() => responses.filter(r => r.path.endsWith('/events')).length >= 2);
  assert.deepEqual(await titles(page), ['Dưỡng mượt', 'Gói siêu tốc']);
  assert.equal(await page.locator('.pc-plan-reason').count(), 0);
  const cold = responses.filter(r => r.path === chat).at(-1).data;
  const [a, b] = cold.choices;
  assert.equal(a.modelVersion, 'knowledge-based-v1');
  assert.deepEqual(events().map(c => c.body.optionId).sort(), [a.optionId, b.optionId].sort());
  await page.locator('.pc-chat textarea').blur();
  await viewport(page, 1440, 900, '01-truoc-phan-hoi');
  await selectB(page).click();
  const send = button(page, 'Gửi phản hồi');
  await send.waitFor();
  assert.equal(await send.isDisabled(), true);
  assert.equal(responses.filter(r => r.path === chat).at(-1).data.stage, 'DATE');
  const plan = calls.at(-1).body;
  assert.deepEqual([plan.action, plan.choiceId, plan.recommendationId, plan.optionId, plan.conversationId, plan.revision],
    ['PLAN', b.id, b.recommendationId, b.optionId, cold.conversationId, cold.revision]);
  assert.equal(feedback().length, 0);
  await page.getByLabel(short).check();
  await viewport(page, 1440, 900, '02-phan-hoi');
  await send.click();
  await page.getByText(confirmed, { exact: true }).waitFor();
  assert.equal(responses.filter(r => r.path.endsWith('/feedback'))[0].status, 201);
  assert.deepEqual(feedback().map(c => c.body), [{ optionId: b.optionId, reasons: ['SHORT_DURATION'] }]);
  await viewport(page, 1440, 900, '03-da-ghi-nhan');
  await page.reload();
  await chatReady(page);
  assert.equal(await toggle(page).count(), 0);
  await message(page, question);
  await page.locator('.pc-plan-reason').first().waitFor();
  assert.deepEqual(await titles(page), ['Gói siêu tốc', 'Dưỡng mượt']);
  const adaptive = responses.filter(r => r.path === chat).at(-1).data;
  assert.equal(adaptive.choices[0].modelVersion, 'adaptive-v2');
  assert.equal(adaptive.petId, cold.petId);
  await page.locator('.pc-chat textarea').blur();
  await viewport(page, 1440, 900, '04-ca-nhan-hoa');
  for (const [width, height] of [[1366,768], [768,1024], [390,844], [360,800]]) {
    await page.setViewportSize({ width, height });
    await page.reload();
    await selectB(page).waitFor();
    await viewport(page, width, height, '05-goi-y-' + width);
  }
  await page.setViewportSize({ width: 1440, height: 900 });
  for (const [label, first] of [['Giá tốt nhất', a.label], ['Nhanh nhất', b.label], ['Dịch vụ quen thuộc', b.label], ['Tự động', b.label]]) {
    const turns = responses.filter(r => r.path === chat).length;
    await button(page, label).click();
    await waitFor(() => responses.filter(r => r.path === chat).length > turns);
    await selectB(page).waitFor();
    assert.equal((await titles(page))[0], first);
    const answer = responses.filter(r => r.path === chat).at(-1).data;
    assert.equal(answer.petId, cold.petId);
    if (label === 'Dịch vụ quen thuộc') assert.match(answer.answer, /chưa có lịch sử/);
    assert.ok(!('priority' in calls.filter(c => c.path === chat).at(-1).body));
  }
  assert.equal(feedback().length, 1);
  await selectB(page).click();
  await send.waitFor();
  await page.getByLabel(short).check();
  offline = true;
  await send.click();
  await button(page, 'Thử lại').waitFor();
  await viewport(page, 1440, 900, '06-thu-lai');
  await message(page, 'Ngày mai buổi sáng');
  await waitFor(() => responses.filter(r => r.path === chat).at(-1).data.stage !== 'DATE');
  await chatReady(page);
  await page.reload();
  await toggle(page).waitFor();
  assert.match(await toggle(page).innerText(), /lựa chọn trước/);
  await toggle(page).click();
  await viewport(page, 1440, 900, '07-cho-phan-hoi');
  await toggle(page).click();
  await page.setViewportSize({ width: 390, height: 844 });
  await toggle(page).click();
  await viewport(page, 390, 844, '08-phan-hoi-390');
  const panel = await page.locator('.pc-feedback').boundingBox();
  const log = await page.getByRole('log').boundingBox();
  assert.ok(panel.y >= log.y && panel.y + panel.height <= log.y + log.height);
  await button(page, 'Bỏ qua').click();
  await page.reload();
  await chatReady(page);
  assert.equal(await toggle(page).count(), 0);
  assert.equal(feedback().length, 2);
  assert.ok(responses.every(r => r.status < 300));
  assert.ok(events().every(r => r.body.eventType === 'DISPLAYED' && Object.keys(r.body).length === 2));
  assert.equal(new Set(events().map(r => r.path + r.body.optionId)).size, events().length);
  assert.ok(calls.every(r => r.body?.action !== 'CONFIRM'));
  const posts = calls.filter(c => c.path === chat);
  assert.equal(new Set(posts.map(c => c.body.requestId)).size, posts.length);
  t.diagnostic('Chat turns ' + posts.length + ', DISPLAYED ' + events().length + ', feedback 201 + injected 503');
});

const id = n => '00000000-0000-4000-8000-' + String(n).padStart(12, '0');
const user = { id: id(1), role: 'CUSTOMER', roles: ['CUSTOMER'], fullName: 'Hà An' };
const base = { conversationId: id(2), revision: 3, stage: 'ADVICE', petId: id(3), tools: ['recommend_services'],
  messages: [{ role: 'assistant', text: 'Bạn chọn phương án nào?' }], slots: [], choices: [], draft: null, booking: null };
const legacy = { id: id(4), label: 'Gói siêu tốc', detail: '140.000 ₫ · 30 phút\nTiết kiệm 10.000 ₫.',
  action: 'PLAN', selected: false, included: false, variantIds: [], productTotal: null };
const card = { ...legacy, optionId: id(5), recommendationId: id(6), modelVersion: 'adaptive-v2', rank: 1,
  personalizationReason: 'Thời lượng ngắn nhất trong các phương án.', feedbackEligible: false };
const offer = { ...base, choices: [card] };
const prompt = { recommendationId: card.recommendationId, optionId: card.optionId, feedbackEligible: true,
  feedbackDeadline: new Date(Date.now() + 3600000).toISOString() };
const dateStage = { ...base, stage: 'DATE', revision: 4, messages: [{ role: 'assistant', text: 'Bạn muốn đặt ngày nào?' }] };
const selected = { ...dateStage, feedbackPrompt: prompt };
const slots = { ...base, stage: 'SLOT', revision: 5, messages: [{ role: 'assistant', text: 'Bạn chọn giờ nhé.' }],
  slots: [{ id: id(8), staffId: id(9), staffName: 'Minh', startTime: '2026-12-20T09:00:00+07:00', endTime: '2026-12-20T09:30:00+07:00' }] };

async function fixture(t, initial, custom, before) {
  const account = { ...user };
  const context = await open(t, { user, accessToken: 'fixture', refreshToken: 'fixture' }, async (route, path, body) => {
    if (custom && await custom(route, path, body, account)) return;
    if (path === '/users/me') return ok(route, account);
    if (path === '/services/categories') return ok(route, []);
    if (path === '/shop/catalog') return ok(route, { products: [{ id: id(21), active: true }],
      variants: [{ id: id(22), productId: id(21), active: true, price: 49000 }] });
    if (path === chat + '/' + base.conversationId) return ok(route, initial);
    if (path.endsWith('/events')) return ok(route, { ...body, recommendationId: path.split('/')[3],
      recordedAt: new Date().toISOString(), duplicate: false });
    if (path.startsWith('/ai/')) return fail(route, 400, 'Unexpected request');
    return ok(route, { content: [], totalPages: 1 });
  });
  const { page } = context;
  await page.addInitScript(([key, value]) => sessionStorage.setItem(key, value),
    ['petcare.bookingChat.' + user.id, base.conversationId]);
  if (before) await before(page);
  await page.goto(url);
  await chatReady(page);
  return context;
}

test('Legacy PLAN, no metadata, no event or feedback when disabled', async t => {
  const { page, calls } = await fixture(t, { ...base, choices: [legacy] }, async (route, path) => {
    if (path === chat) { await ok(route, dateStage); return true; }
  });
  assert.equal(await page.locator('.pc-plan-detail').innerText(), legacy.detail);
  assert.equal(await button(page,'Vì sao được gợi ý?').count(), 0);
  assert.equal(await page.locator('.pc-plan-reason,.pc-priorities').count(), 0);
  await selectB(page).focus();
  await page.keyboard.press('Enter');
  await page.getByText('Bạn muốn đặt ngày nào?').waitFor();
  assert.equal(await toggle(page).count(), 0);
  assert.equal(calls.length, 2);
  assert.equal(calls[1].body.choiceId, legacy.id);
  assert.ok(!('recommendationId' in calls[1].body || 'optionId' in calls[1].body));
});

test('Mixed V1 and PRODUCT retain catalog validation, total and basket', async t => {
  const mixed = { ...card, modelVersion: 'knowledge-based-v1', variantIds: [id(22)], productTotal: 49000 };
  const product = { ...legacy, id: id(23), action: 'PRODUCT', label: 'Khăn tắm', variantIds: [id(22)], productTotal: 49000 };
  const { page, events, feedback } = await fixture(t, { ...base, choices: [mixed, product] });
  assert.equal(await button(page,'Vì sao được gợi ý?').count(), 0);
  assert.equal(await page.locator('.pc-plan-reason,.pc-priorities').count(), 0);
  for (const buy of await button(page, 'Thêm vào giỏ').all()) {
    await buy.click();
    await button(page, 'Xem giỏ hàng').waitFor();
  }
  const cart = await page.evaluate(key => JSON.parse(sessionStorage.getItem(key)), 'shop.cart.' + user.id);
  assert.deepEqual(cart, { [id(22)]: 2 });
  assert.equal(await selectB(page).count(), 1);
  assert.equal(events().length, 1);
  assert.equal(feedback().length, 0);
});

test('Incomplete tracking reloads the session without selecting or logging the invalid card', async t => {
  const { page, calls } = await fixture(t, { ...base, choices: [{ ...card, optionId: null }] });
  await button(page, 'Tải lại gợi ý').click();
  await chatReady(page);
  assert.deepEqual(calls.map(c => c.method), ['GET', 'GET']);
  assert.equal(await page.locator('.pc-plan-reason').count(), 0);
});

test('One plan, missing snapshot, network failure and reload never submit a choice', async t => {
  let attempts = 0;
  const {page, calls} = await fixture(t, offer, async (route, path) => {
    if (!path.endsWith('/explanation')) return;
    if (++attempts === 1) await route.abort('failed');
    else await ok(route, { recommendationId: card.recommendationId, options: [] });
    return true;
  });
  assert.equal(await button(page, 'So sánh phương án').count(), 0);
  const why = button(page, 'Vì sao được gợi ý?');
  await why.press('Enter');
  await button(page, 'Thử lại').click();
  await page.getByText(/Chưa đủ thông tin/).waitFor();
  await page.keyboard.press('Escape');
  await page.reload();
  await why.waitFor();
  assert.equal(attempts, 2);
  assert.ok(calls.every(c => c.method === 'GET' || c.body.eventType === 'DISPLAYED'));
});

test('Comparison binds two options to their revision and recovers from stale PLAN', async t => {
  const other = { ...card, id: id(41), optionId: id(42), rank: 2, label: 'Gói thêm' };
  const choices = [card,other];
  let picked;
  const {page, calls} = await fixture(t, {...offer, choices}, async (route, path, body) => {
    if (path.endsWith('/explanation')) {
      await ok(route, {recommendationId: card.recommendationId, modelVersion: card.modelVersion,
        needs: [], basis: 'Gợi ý theo nhu cầu', options: choices.map(c => ({
          name: c.label, optionId: c.optionId, rank: c.rank, totalPrice: 0, durationMinutes: 15, score: 90,
          extras: [], components: [],
        })), comparisons: [{higherId: card.optionId, lowerId: other.optionId, priceDelta: 0, minutesDelta: 0, scoreDelta: 0}]});
      return true;
    }
    if (path === chat) { picked = body; await fail(route,409,'CHAT_CHANGED'); return true; }
    if (picked && path.startsWith(chat + '/')) { await ok(route,slots); return true; }
  });
  await button(page, 'So sánh phương án').click();
  await page.getByText(/cùng thời lượng và cùng giá/).waitFor();
  assert.equal(await page.getByRole('dialog').getByRole('combobox').count(), 0);
  assert.equal(picked, undefined);
  await button(page, 'Chọn hạng 2').click();
  await page.getByText('Bạn chọn giờ nhé.').waitFor();
  assert.deepEqual([picked.action, picked.revision, picked.choiceId, picked.optionId, picked.recommendationId],
    ['PLAN',base.revision,other.id,other.optionId,other.recommendationId]);
  assert.equal(await page.getByRole('dialog').count(), 0);
  assert.equal(await button(page, 'So sánh phương án').count(), 0);
  assert.equal(calls.filter(c => c.path === chat).length, 1);
  assert.equal(calls.filter(c => c.body?.eventType === 'SELECTED' || c.path.endsWith('/feedback')).length, 0);
});

test('Pending multi-reason summary uses only the verified pet, including unchanged values', async t => {
  const pending = {...dateStage, pendingFeedback:[prompt], messages:[{role:'assistant',text:'Đặt lịch cho Bông'}]};
  const equal = { beforePercent: 25, afterPercent: 25, deltaPoints: 0 };
  const {page} = await fixture(t, pending, async (route, path, body) => {
    if (!path.endsWith('/feedback')) return;
    await ok(route, {...body, recommendationId:card.recommendationId, preferenceUpdated:true, duplicate:false,
      feedbackCount:5, learningSummary:{ previousRevision:4,currentRevision:5,petName:'Mimi',
        price:{beforePercent:60,afterPercent:59,deltaPoints:-1},duration:{beforePercent:15,afterPercent:16,deltaPoints:1},
        history:equal }},201);
    return true;
  });
  await page.reload();
  await toggle(page).click();
  await page.getByLabel(short).check();
  await page.getByLabel('Giá cả phù hợp').check();
  await button(page,'Gửi phản hồi').click();
  const panel = page.locator('.pc-learning');
  await button(panel,'Xem thay đổi sở thích').click();
  const text = await panel.innerText();
  for (const part of ['giá cả phù hợp','thời gian thực hiện ngắn','Mimi','Không đổi']) assert.ok(text.includes(part));
  assert.doesNotMatch(text,/Bông/);
  await page.keyboard.press('Escape');
  assert.equal(await panel.locator('.pc-weight').count(),0);
  await page.keyboard.press('Escape');
  assert.equal(await panel.count(),0);
});

test('PLAN network retry freezes the body, conflict triggers GET and never replays stale PLAN', async t => {
  let tries = 0;
  const { page, calls, feedback } = await fixture(t, offer, async (route, path) => {
    if (path === chat) {
      if (++tries === 1) await route.abort('failed');
      else await fail(route, 409, 'CHAT_CHANGED');
      return true;
    }
    if (path.startsWith(chat + '/') && tries) { await ok(route, slots); return true; }
  });
  await selectB(page).evaluate(el => { el.click(); el.click(); });
  await button(page, 'Gửi lại yêu cầu').click();
  await page.getByText('Bạn chọn giờ nhé.').waitFor();
  const plans = calls.filter(c => c.path === chat);
  assert.equal(plans.length, 2);
  assert.deepEqual(plans[1], plans[0]);
  assert.equal(plans[0].body.revision, base.revision);
  assert.equal(plans[0].body.choiceId, card.id);
  assert.equal(plans[0].body.optionId, card.optionId);
  assert.ok(plans[0].body.requestId);
  assert.equal(calls.at(-1).path, chat + '/' + base.conversationId);
  assert.equal(feedback().length, 0);
  assert.equal(await selectB(page).count(), 0);
});

test('Feedback timeout offers retry without claiming learning or blocking the next booking step', async t => {
  const { page, feedback } = await fixture(t, selected, async (route, path) => {
    if (path.endsWith('/feedback')) return true; // Leave the response pending until the client aborts.
    if (path === chat) { await ok(route, slots); return true; }
  });
  await page.getByLabel(short).check();
  await button(page, 'Gửi phản hồi').click();
  await button(page, 'Thử lại').waitFor({ timeout: 22000 });
  assert.equal(feedback().length, 1);
  assert.equal(await page.locator('.pc-learning').count(), 0);
  assert.equal(await page.getByText(confirmed).count(), 0);
  await message(page, 'Ngày mai');
  await page.getByText('Bạn chọn giờ nhé.').waitFor();
  assert.ok(await page.getByText('Minh').isEnabled());
});

test('Two reasons, 503 then network then duplicate 200, booking advances during submission', async t => {
  let tries = 0;
  const release = Promise.withResolvers();
  const { page, calls, feedback } = await fixture(t, selected, async (route, path, body) => {
    if (path === chat) { await ok(route, slots); return true; }
    if (path.endsWith('/feedback')) {
      if (++tries === 1) await fail(route, 503, 'FEEDBACK_UNAVAILABLE');
      else if (tries === 2) await route.abort('failed');
      else {
        await release.promise;
        await ok(route, { ...body, recommendationId: prompt.recommendationId, preferenceUpdated: false, duplicate: true, feedbackCount: 1 });
      }
      return true;
    }
  });
  const send = button(page, 'Gửi phản hồi');
  assert.equal(await send.isDisabled(), true);
  await page.getByLabel(short).check();
  await page.getByLabel('Giá cả phù hợp').check();
  await send.evaluate(el => { el.click(); el.click(); });
  const retry = button(page, 'Thử lại');
  await retry.waitFor();
  assert.equal(await page.getByLabel(short).isDisabled(), true);
  assert.equal(await page.getByLabel(short).isChecked(), true);
  assert.equal(feedback().length, 1);
  await retry.click();
  await waitFor(() => tries === 2);
  await retry.waitFor();
  await retry.evaluate(el => { el.click(); el.click(); });
  await waitFor(() => tries === 3);
  assert.equal(await button(page, 'Đang gửi…').isDisabled(), true);
  assert.equal(await page.getByText(confirmed).count(), 0);
  await message(page, 'Ngày mai');
  await page.getByText('Bạn chọn giờ nhé.').waitFor();
  assert.equal(await toggle(page).count(), 1);
  release.resolve();
  await page.getByText(confirmed, { exact: true }).waitFor();
  assert.equal(feedback().length, 3);
  assert.equal(await page.locator('.pc-learning').count(),0);
  assert.ok(await page.getByText('Minh').isEnabled());
  assert.equal(calls.filter(c => c.path === chat).length, 1);
  for (const call of feedback()) assert.deepEqual(call.body, { optionId: card.optionId, reasons: ['SHORT_DURATION', 'LOW_PRICE'] });
  await page.reload();
  await chatReady(page);
  assert.equal(await toggle(page).count(), 0);
});

test('Feedback 400 permits correction, 401 refresh preserves request, 409/410/422 retire prompts', async t => {
  const items = [prompt, ...[10, 11, 12, 13].map(n => ({ ...prompt, recommendationId: id(n), optionId: id(n + 20) }))];
  const results = [[400,'INVALID_FEEDBACK'], [401,'UNAUTHORIZED'], [409,'OPTION_NOT_SELECTED'], [409,'FEEDBACK_CONFLICT'],
    [410,'FEEDBACK_EXPIRED'], [422,'FEEDBACK_NOT_ELIGIBLE'], [409,'ADAPTIVE_DISABLED']];
  const { page, feedback } = await fixture(t, { ...selected, pendingFeedback: items }, async (route, path) => {
    if (path === '/auth/refresh') { await ok(route, { accessToken: 'rotated', refreshToken: 'new' }); return true; }
    if (path.endsWith('/feedback')) { await fail(route, ...results.shift()); return true; }
  });
  assert.equal(await toggle(page).count(), 1);
  assert.match(await toggle(page).innerText(), /\(5\)/);
  await page.getByLabel(short).check();
  await button(page, 'Gửi phản hồi').click();
  await page.getByText(/chưa hợp lệ/).waitFor();
  await page.getByLabel('Giá cả phù hợp').check();
  for (const pattern of [/chưa được chọn/, /ghi nhận trước đó/, /đã kết thúc/, /không còn nhận/, /tạm ngừng/]) {
    if (await toggle(page).getAttribute('aria-expanded') === 'false') {
      await toggle(page).click();
      await page.getByLabel(short).check();
    }
    await button(page, 'Gửi phản hồi').click();
    await page.getByText(pattern).waitFor();
  }
  assert.equal(feedback().length, 7);
  assert.deepEqual(feedback()[1], feedback()[2]);
  assert.equal(await toggle(page).count(), 0);
});

test('Per-plan availability uses studio time, works on narrow screens and never submits a slot', async t => {
  const date = '2027-03-01';
  const choices = [card, { ...card, id:id(30), optionId:id(31), rank:2, label:'Combo cơ bản' }].map((choice, i) => ({ ...choice, availability: i === 0 ?
    { date, staffCount:1, earliest:date+'T06:15:00Z', staffName:'An Nguyễn' } : { date, staffCount:0 } }));
  const {page,calls} = await fixture(t, { ...offer, choices });
  await page.getByText('Sớm nhất 13:15 · 01/03/2027').waitFor();
  await page.getByText('An Nguyễn · Chưa giữ chỗ').waitFor();
  await page.getByText(/Chưa có giờ phù hợp/).first().waitFor();
  for (const width of [1366,360]) {
    await page.setViewportSize({width, height:820});
    await page.locator('.pc-plan-availability').first().scrollIntoViewIfNeeded();
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
    await page.screenshot({path:'../services/backend/target/availability-'+width+'.png'});
  }
  assert.equal(calls.some(call => ['SLOT','PLAN','CONFIRM'].includes(call.body?.action)),false);
});

test('Filters send explicit chat messages and leave the original offer unselected', async t => {
  const { page, calls } = await fixture(t, offer, async (route, path, body) => {
    if (path === chat && body?.action === 'MESSAGE') { await ok(route, offer); return true; }
  });
  await button(page, 'Lọc dịch vụ').click();
  await button(page, 'Chỉ đúng nhu cầu').click();
  await waitFor(() => calls.some(call => call.body?.message === 'Gợi ý lại, chỉ đúng nhu cầu'));
  assert.equal(calls.some(call => call.body?.action === 'PLAN'), false);
});

test('Real scroll root, tall cards, simulated hidden tab, StrictMode and cleanup when leaving chat', async t => {
  const tall = { ...card, rank: 2, label: 'Gói chăm sóc cho bé ' + 'mượt'.repeat(28),
    detail: 'Các bước đã gồm trong dịch vụ.\n'.repeat(45) };
  const other = { ...card, id: id(40), optionId: id(41), personalizationReason: ' ', label: 'Dưỡng mượt' };
  const { page, events, calls } = await fixture(t, { ...base, choices: [tall, other] }, null, async page => {
    await page.setViewportSize({ width: 360, height: 800 });
    await page.addInitScript(() => {
      window.hiddenTest = true;
      Object.defineProperty(document, 'visibilityState', { get: () => window.hiddenTest ? 'hidden' : 'visible' });
      window.observed = new Set();
      window.watched = new Set();
      window.IntersectionObserver = class extends IntersectionObserver {
        observe(el) {
          if (this.root?.getAttribute('role') === 'log') window.observed.add(this);
          super.observe(el);
        }
        disconnect() { window.observed.delete(this); super.disconnect(); }
      };
      for (const [target, types] of [[document, ['visibilitychange']], [window, ['scroll', 'resize']]]) {
        for (const method of ['addEventListener', 'removeEventListener']) {
          const original = target[method];
          target[method] = function (type, fn, ...rest) {
            if (types.includes(type)) window.watched[method === 'addEventListener' ? 'add' : 'delete'](fn);
            return original.call(this, type, fn, ...rest);
          };
        }
      }
    });
  });
  await viewport(page, 360, 800);
  assert.deepEqual(await titles(page), [tall.label, other.label]);
  assert.equal(await page.locator('.pc-plan-reason').count(), 1);
  assert.equal(calls.length, 1);
  assert.equal(await page.evaluate(() => observed.size), 1);
  const listeners = await page.evaluate(() => watched.size);
  await page.evaluate(() => { window.hiddenTest = false; document.dispatchEvent(new Event('visibilitychange')); });
  await waitFor(() => events().length === 1);
  assert.equal(events()[0].body.optionId, tall.optionId);
  await page.locator('.pc-chat textarea').fill('Thay đổi ô nhập');
  await page.getByRole('log').evaluate(log => { log.scrollTop = log.scrollHeight; });
  await waitFor(() => events().length === 2);
  assert.equal(events()[1].body.optionId, other.optionId);
  await page.getByRole('log').evaluate(log => { log.scrollTop = 0; });
  await page.waitForTimeout(150);
  assert.equal(events().length, 2);
  await page.getByRole('navigation', { name: 'Điều hướng trên điện thoại' }).getByText('Thú cưng').click();
  await page.getByRole('log').waitFor({ state: 'detached' });
  await waitFor(() => page.evaluate(() => observed.size === 0));
  assert.ok(await page.evaluate(() => watched.size) < listeners);
  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
  assert.equal(events().length, 2);
});

test('DISPLAYED ignores invalid acknowledgements, caps retries and stops on unmount', async t => {
  let tries = 0;
  const { page, events } = await fixture(t, offer, async (route, path, body) => {
    if (!path.endsWith('/events')) return;
    if (++tries === 1) await ok(route, { ...body, recommendationId: id(99), recordedAt: new Date().toISOString(), duplicate: false });
    else await fail(route, 503, 'EVENT_UNAVAILABLE');
    return true;
  });
  await waitFor(() => events().length === 3);
  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
  await page.waitForTimeout(1000);
  assert.equal(events().length, 3);
  assert.equal(await page.getByRole('alert').count(), 0);
  await page.reload();
  await waitFor(() => events().length === 4);
  await page.locator('.pc-sidebar').getByText('Thú cưng của tôi').click();
  await page.getByRole('log').waitFor({ state: 'detached' });
  await page.waitForTimeout(950);
  assert.equal(events().length, 4);
});

test('Restoring pending choices does not infer a pet, leak across users or send on skip', async t => {
  const other = { ...prompt, recommendationId: id(56), optionId: id(57) };
  const pending = { ...base, stage: 'COLLECTING', pendingFeedback: [prompt, prompt, other,
    { ...prompt, optionId: id(58), feedbackEligible: false }, { ...prompt, optionId: id(59), feedbackDeadline: '2020-01-01T00:00:00Z' }],
    messages: [{ role: 'assistant', text: 'Đặt lịch cho Bông' }] };
  const { page, calls, feedback } = await fixture(t, pending, async (route, path, body, account) => {
    if (path === '/users/me' && route.request().headers().authorization === 'Bearer fixture2') account.id = id(60);
    if (path === chat && body.action === 'START') {
      await ok(route, { ...dateStage, conversationId: id(61), petId: id(62) });
      return true;
    }
  });
  assert.match(await toggle(page).innerText(), /\(2\)/);
  await toggle(page).click();
  await page.getByLabel(short).check();
  await button(page, 'Xem lựa chọn khác').click();
  assert.equal(await page.getByLabel(short).isChecked(), false);
  assert.doesNotMatch(await page.locator('.pc-feedback').innerText(), /Bông|Mimi/);
  await button(page, 'Bỏ qua').click();
  await page.reload();
  await toggle(page).waitFor();
  assert.doesNotMatch(await toggle(page).innerText(), /\(2\)/);
  const saved = await page.evaluate(key => sessionStorage.getItem(key), 'petcare.chatFeedback.' + user.id);
  assert.ok(saved.includes(other.optionId) && !saved.includes('SHORT_DURATION'));
  await page.evaluate(account => {
    sessionStorage.setItem('user', JSON.stringify(account));
    sessionStorage.setItem('accessToken', 'fixture2');
    window.dispatchEvent(new Event('petcare-auth-updated'));
  }, { ...user, id: id(60) });
  await waitFor(() => calls.some(c => c.body?.action === 'START'));
  await page.getByText('Bạn muốn đặt ngày nào?').waitFor();
  assert.equal(await toggle(page).count(), 0);
  assert.equal(feedback().length, 0);
});

test('Local deadline closes the panel and never extends a prompt on reload', async t => {
  const expiring = { ...prompt, feedbackDeadline: new Date(Date.now() + 2600).toISOString() };
  const { page, feedback } = await fixture(t, { ...selected, feedbackPrompt: expiring });
  await page.getByLabel(short).check();
  await page.getByText('Thời hạn phản hồi đã kết thúc.').waitFor();
  await page.reload();
  await chatReady(page);
  assert.equal(await toggle(page).count(), 0);
  assert.equal(feedback().length, 0);
});

test('Disabled V1 tracks views and PLAN without offering learning or inventing a reason', async t => {
  const disabled = { ...card, modelVersion: 'knowledge-based-v1', personalizationReason: undefined };
  const { page, events, feedback, calls } = await fixture(t, { ...base, choices: [disabled] }, async (route, path) => {
    if (path === chat) { await ok(route, dateStage); return true; }
  });
  await waitFor(() => events().length === 1);
  assert.equal(await page.locator('.pc-plan-reason').count(), 0);
  await selectB(page).click();
  await page.getByText('Bạn muốn đặt ngày nào?').waitFor();
  assert.equal(calls.at(-1).body.optionId, disabled.optionId);
  assert.equal(await toggle(page).count(), 0);
  assert.equal(feedback().length, 0);
});

test('Expired conversation and unavailable or disabled feedback never replay stale operations', async t => {
  let selectedPlan = false;
  const { page, calls } = await fixture(t, offer, async (route, path) => {
    if (path === chat) {
      selectedPlan = true;
      await fail(route, 409, 'CHAT_EXPIRED');
      return true;
    }
    if (path.startsWith(chat + '/') && selectedPlan) { await fail(route, 404, 'NOT_FOUND'); return true; }
  });
  await selectB(page).click();
  await page.getByText(/Cuộc trò chuyện đã hết hạn/).waitFor();
  assert.equal(calls.filter(c => c.path === chat).length, 1);
  assert.equal(await selectB(page).count(), 0);
  assert.equal(await button(page, 'Gửi lại yêu cầu').count(), 0);

  const pendingFeedback = [10, 11].map(n => ({ ...prompt, recommendationId: id(n), optionId: id(n + 20) }));
  let count = 0;
  const { page: pendingPage } = await fixture(t, { ...selected, pendingFeedback }, async (route, path) => {
    if (!path.endsWith('/feedback')) return;
    if (++count === 1) await fail(route, 404, 'RECOMMENDATION_NOT_FOUND');
    else await fail(route, 409, 'ADAPTIVE_DISABLED');
    return true;
  });
  await pendingPage.getByLabel(short).check();
  await button(pendingPage, 'Gửi phản hồi').click();
  await pendingPage.getByText(/không còn nhận/).waitFor();
  assert.match(await toggle(pendingPage).innerText(), /\(2\)/);
  await toggle(pendingPage).click();
  await pendingPage.getByLabel(short).check();
  await button(pendingPage, 'Gửi phản hồi').click();
  await pendingPage.getByText(/tạm ngừng/).waitFor();
  assert.equal(await toggle(pendingPage).count(), 0);
});

test('Study consent, cancellation and both counterbalanced tasks', async t => {
  let arm = 0;
  const { page, calls } = await fixture(t, base, async (route, path, body) => {
    if (path !== '/ai/recommendations/study') return false;
    await ok(route, { protocol: 1, arm, submitted: !!body });
    return true;
  });
  const dialog = page.getByRole('dialog');
  await button(page, 'Khảo sát').click();
  await button(dialog, 'Bắt đầu khảo sát').click();
  assert.equal(await dialog.getByRole('checkbox').count(), 1);
  await page.keyboard.press('Escape');
  assert.equal(calls.filter(c => c.method === 'POST').length, 0);
  for (arm = 0; arm < 4; arm++) {
    await button(page, 'Khảo sát').click();
    await dialog.getByRole('checkbox').check();
    await button(dialog, 'Bắt đầu khảo sát').click();
    for (const i of [0, 1]) {
      const price = arm % 2 === i;
      await dialog.getByText(price ? '200.000 ₫' : '340.000 ₫', { exact:true }).waitFor();
      assert.equal(await dialog.locator('.pc-difference').count(), Number(price === (arm < 2)));
      for (const [name,value] of Object.entries({choice:0,reason:price?'PRICE':'TIME',clarity:4,satisfaction:3}))
        await dialog.locator('input[name="'+name+'"][value="'+value+'"]').check();
      await button(dialog, i ? 'Gửi khảo sát' : 'Tiếp theo').click();
    }
    await button(dialog, 'Đóng khảo sát').click();
    const post = calls.filter(c => c.method === 'POST').at(-1);
    assert.equal(post.body.price.reason, 'PRICE');
    assert.equal(post.body.time.reason, 'TIME');
    assert.equal(post.body.consent, true);
    assert.equal(post.body.arm, arm);
  }
});

test('Owner sees aggregate survey responses on demand including the empty state', async t => {
  const account = { ...user, role: 'OWNER', roles:['OWNER'] };
  let requested = 0;
  const { page } = await open(t, { user:account, accessToken:'fixture' }, async (route,path) => {
    if (path === '/users/me') return ok(route, account);
    if (path === '/analytics/dashboard') return ok(route, { month:'2026-12', totalRevenue:0, paidBookings:0, totalBookings:0,
      completedBookings:0, services:[], ratings:{count:0} });
    if (path === '/ai/recommendations/study/summary') {
      return ok(route, requested++ === 0 ? [] : [false,true].map(explained => ({
        explained, participants:20, priceCases:explained ? 9 : 11, explainedFirst:12, understoodPercent:50, firstChoicePercent:65, declinedPercent:5,
        clarity:4, satisfaction:3.5,
      })));
    }
    return ok(route, []);
  });
  await page.goto(server.resolvedUrls.local[0]+'dashboard?tab=analytics');
  await button(page,'Xem kết quả khảo sát').click();
  await page.getByText('Chưa có khách hoàn thành khảo sát.').waitFor();
  await button(page,'Tải lại khảo sát').click();
  await page.getByText(/20 tài khoản/).waitFor();
  assert.equal(await page.getByRole('cell',{name:'3,5 / 5'}).count(),2);
  await page.getByText(/9 khách xem giải thích.+11 khách xem giải thích.+12 khách xem/).scrollIntoViewIfNeeded();
  assert.doesNotMatch(await page.locator('body').innerText(), /NaN|undefined/);
  await page.screenshot({path:'../services/backend/target/study-owner.png'});
});

test('Operations shows request denominators, empty days, reload failure and recovery', async t => {
  const account = { ...user, role: 'OWNER', roles:['OWNER'] };
  const daily = [{date:'2026-12-21',requests:30,offered:27,displayed:24,selected:18,firstSelected:12,
    feedback:9,noCandidates:3,adaptive:7,explicitPriority:2,invalidProfile:0},
    {date:'2026-12-22',requests:10,offered:9,displayed:8,selected:6,firstSelected:4,
      feedback:3,noCandidates:1,adaptive:2,explicitPriority:1,invalidProfile:0}];
  const traffic = {calls:0,errors:0,meanMillis:null};
  let broken = false;
  const {page, calls} = await open(t, {user:account, accessToken:'fixture'}, async (route,path) => {
    if (path === '/users/me') return ok(route, account);
    if (path === '/analytics/dashboard') return ok(route, {month:'2026-12',totalRevenue:0,paidBookings:0,
      totalBookings:0, completedBookings:0,services:[],ratings:{count:0}});
    if (path !== '/ai/operations') return ok(route, []);
    if (broken) return fail(route,503,'offline');
    const days = new URL(route.request().url()).searchParams.get('days');
    return ok(route, {measuredAt:'2026-12-22T09:30:00Z',monitoringSince:'2026-12-21T03:15:00Z',
      daily:days === '7' ? daily : [], recommendationEngine:days === '7' ? {calls:42,errors:1,meanMillis:31.2} : traffic,
      backendHttp:{calls:1223,errors:0,meanMillis:12.5}});
  });
  await page.goto(server.resolvedUrls.local[0]+'dashboard?tab=ai-operations');
  await page.getByText('40 lượt gợi ý').waitFor();
  const measures = page.locator('.ops-measure');
  assert.deepEqual(await measures.locator('strong').allTextContents(), ['90%', '88,9%', '66,7%', '66,7%', '50%']);
  await page.screenshot({path:'../services/backend/target/ops-wide.png',fullPage:true});
  await page.locator('.pc-ops summary').click();
  assert.equal(await page.locator('.pc-ops tbody tr').count(),2);
  for (const width of [1024,768,390,360]) {
    await page.setViewportSize({width,height:844});
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth &&
      document.querySelector('.pc-ops').getBoundingClientRect().right <= innerWidth),true);
  }
  await page.screenshot({path:'../services/backend/target/ops-360.png',fullPage:true});
  await button(page,'30 ngày').click();
  await page.getByText('Chưa có lượt gợi ý dịch vụ').waitFor();
  await page.getByText('Chưa ghi nhận yêu cầu.').waitFor();
  assert.doesNotMatch(await page.locator('.pc-ops').innerText(), /NaN|undefined|40 lượt/);
  broken = true;
  await button(page,'Làm mới').click();
  await page.getByRole('alert').filter({hasText:'Chưa tải'}).waitFor();
  broken = false;
  await button(page,'Thử lại').click();
  await button(page,'Làm mới').waitFor();
  assert.ok(calls.every(c => c.method === 'GET'));
});
