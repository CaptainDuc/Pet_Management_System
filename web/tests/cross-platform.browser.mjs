// Run via CrossPlatformIT, with a disposable PostgreSQL and Agent disabled.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { mkdir } from 'node:fs/promises';
import { resolve, sep } from 'node:path';
import { createServer } from 'vite';

const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_CORE || 'playwright-core');
const api = process.env.PETCARE_TEST_BACKEND;
assert.match(api, /^http:\/\/127\.0\.0\.1:\d+$/);
const output = resolve('logs/run44',process.argv.includes('--android')?'android':'expo-web');
const legacy = process.argv.includes('--legacy');
const bundle = resolve(legacy ? process.env.PETCARE_LEGACY_EXPORT : process.env.PETCARE_EXPO_EXPORT || 'logs/catalog-4.3/export');
const failure = resolve('services/backend/target/failed43.png');
process.chdir('web');
await mkdir(output, { recursive: true });
const browser = await chromium.launch();
const server = await createServer({
  server: { host: '127.0.0.1', port: 0 },
  define: Object.fromEntries(['VITE_API_URL','VITE_NOTIFICATION_URL','VITE_PAYMENT_URL']
    .map(key => ['import.meta.env.' + key, '"/api/v1"'])),
});
const fresh = 'Combo tắm, tai và móng';
const question = 'Gợi ý tắm vệ sinh, vệ sinh tai và cắt và mài móng, ngân sách 400000 đồng, tối đa 120 phút';
const button = (root,name) => root.getByRole('button',{name,exact:true});
const shot = (page,name) => page.screenshot({ path:output+'/'+name+'.png',animations:'disabled' });
const response = (page,path) => page.waitForResponse(r => r.url().endsWith(path) && r.request().method()==='POST');
const errors = [];
let current;
async function client(email, mobile=false) {
  assert.match(email,/^user\d+@test\.petcare\.vn$/);
  const password = process.env.CATALOG_PASS;
  const page = current = await browser.newPage({ viewport:mobile?{width:390,height:844}:{width:1366,height:890}, locale:'vi-VN' });
  page.setDefaultTimeout(16000);
  page.on('pageerror', e=>{ errors.push(e.message); console.error('Client exception',e.name); });
  const host = server.resolvedUrls.local[0];
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (!['127.0.0.1','localhost'].includes(url.hostname)) return route.abort();
    if (url.pathname.startsWith('/api/v1/')) {
      if (url.pathname.startsWith('/api/v1/notifications/')) return route.fulfill({ json:{ data:{count:0} } });
      if (url.pathname.includes('/payment')) return route.abort();
      const res = await route.fetch({ url:api+url.pathname+url.search });
      if (!res.ok()) errors.push(res.status()+' '+url.pathname);
      if (!res.ok() || url.pathname.startsWith('/api/v1/ai/')) console.log(res.status(),url.pathname.split('/').at(-1));
      return route.fulfill({ response:res,headers:{ ...res.headers(),'access-control-allow-origin':'*' } });
    }
    if (!mobile) return route.continue();
    const file = resolve(bundle,'.'+(url.pathname.includes('.')?url.pathname:'/index.html'));
    if (!file.startsWith(bundle+sep)) return route.abort();
    return route.fulfill({path:file});
  });
  if (mobile) {
    await page.goto('http://127.0.0.1:18430/');
    await page.getByLabel('Email',{exact:true}).fill(email);
    await page.getByLabel('Mật khẩu',{exact:true}).fill(password);
    await button(page,'Đăng nhập').click();
    const start = response(page,'/ai/booking-chat');
    await button(page,'Trợ lý PetCare').click();
    assert.equal((await start).status(),200);
  } else {
    const login = await fetch(api+'/api/v1/auth/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({email,password})});
    assert.equal(login.status,200);
    await page.addInitScript(({user,accessToken,refreshToken})=>{
      sessionStorage.setItem('user',JSON.stringify(user));
      sessionStorage.setItem('accessToken',accessToken);
      sessionStorage.setItem('refreshToken',refreshToken);
    },(await login.json()).data);
    await page.goto(host+'dashboard?tab=ai-chat');
  }
  return page;
}
async function send(page,mobile=false,message=question) {
  current = page;
  const input = mobile ? page.getByLabel(legacy ? 'Tin nhắn cho trợ lý AI' : 'Tin nhắn cho trợ lý PetCare') : page.locator('.pc-chat textarea');
  const result = page.waitForResponse(r=>r.url().endsWith('/ai/booking-chat') && r.request().postDataJSON()?.message===message);
  await input.fill(message);
  if (mobile) await button(page,'Gửi tin nhắn').click();
  else await input.press('Enter');
  const data = (await (await result).json()).data;
  assert.equal(data.choices.length,3);
  assert.match(data.choices.find(c=>c.label===fresh).detail,/gồm .*Tắm vệ sinh.*Vệ sinh & nhổ lông tai.*Cắt & mài dũa móng/);
  return data.choices;
}
async function learnOnWeb(web) {
  await web.locator('.pc-chat [role=log][aria-busy=false] p').first().waitFor();
  const cold = await send(web);
  assert.equal(cold[0].modelVersion,'knowledge-based-v1');
  assert.equal(cold[1].label,fresh);
  await web.getByRole('article',{name:fresh}).waitFor();
  await shot(web,'00-web-cold');
  await button(web.getByRole('article',{name:fresh}),'Chọn phương án').click();
  await web.getByLabel('Thời gian thực hiện ngắn').check();
  await shot(web,'01-web-short');
  const first = response(web,'/feedback');
  await button(web,'Gửi phản hồi').click();
  assert.equal((await first).status(),201);
  await web.getByText('Đã ghi nhận phản hồi của bạn.').waitFor();
  console.log('Web SHORT_DURATION 201');
}

async function learnOnExpoWeb() {
  const expo = await client(process.env.CATALOG_CUSTOMER,true);
  const events = [];
  expo.on('request',r=>{ if(r.url().endsWith('/events')) events.push(r.postDataJSON()); });
  const visible = response(expo,'/events');
  const plans = await send(expo,true,question + ', sáng mai');
  const top = plans[0];
  assert.equal(top.availability.staffCount, 0);
  await expo.getByText(/Chưa có giờ phù hợp/).first().waitFor();
  assert.equal(top.modelVersion,'adaptive-v2');
  assert.equal(top.label,fresh);
  assert.ok(top.personalizationReason);
  assert.equal((await visible).status(),200);
  assert.equal(events[0].optionId,top.optionId);
  await shot(expo,'02-expo-web-plan');
  const writes = [];
  const trackWrites = req => {
    if (req.method() === 'POST' && /\/(booking-chat|feedback)$/.test(req.url())) writes.push(req.url());
  };
  expo.on('request', trackWrites);
  await expo.route('**/explanation', r => r.fulfill({status:503, json:{message:'offline'}}), {times:1});
  await button(expo,'Vì sao được gợi ý?').first().click();
  await button(expo,'Thử lại').click();
  await button(expo,'Xem cách PetCare đánh giá').click();
  await expo.getByText(/Điểm dùng để xếp hạng/).waitFor();
  await shot(expo,'p2-why');
  await button(expo,'Đóng giải thích').click();
  await button(expo,'So sánh phương án').first().click();
  await button(expo,'Hạng 2 và 3').click();
  await button(expo,'Xem chênh lệch điểm').click();
  await expo.getByText(/Tổng điểm hiển thị/).waitFor();
  await shot(expo,'p2-compare');
  await button(expo,'Hạng 1 và 2').click();
  expo.off('request',trackWrites);
  assert.deepEqual(writes, []);
  // Exercise reload and lost-response retry against the real conversation.
  await expo.route('**/ai/booking-chat',route=>route.fulfill({status:409,json:{message:'CHAT_CHANGED'}}),{times:1});
  const latest = expo.waitForResponse(r=>r.url().includes('/ai/booking-chat/') && r.request().method()==='GET');
  await button(expo,'Chọn phương án hạng 1').click();
  assert.equal((await latest).status(),200);
  let original;
  await expo.route('**/ai/booking-chat',route=>{
    original = route.request().postData();
    return route.abort('failed');
  },{times:1});
  await button(expo,'Chọn phương án').first().click();
  await button(expo,'Gửi lại yêu cầu').waitFor();
  const pick = response(expo,'/ai/booking-chat');
  await button(expo,'Gửi lại yêu cầu').click();
  const result = await pick;
  assert.equal(result.request().postData(),original);
  const body = result.request().postDataJSON();
  assert.ok(body.requestId && body.revision && body.choiceId===top.id && body.optionId===top.optionId && body.recommendationId===top.recommendationId);
  assert.equal(result.status(),200);
  assert.ok(events.every(e=>e.eventType==='DISPLAYED'));
  assert.equal(new Set(events.map(e=>e.optionId)).size,events.length);
  await button(expo,'Thu gọn').click();
  await button(expo,'Phản hồi về gợi ý (1)').click();
  const restored = response(expo,'/ai/booking-chat');
  await expo.reload();
  const snapshot = (await (await restored).json()).data;
  assert.equal(snapshot.pendingFeedback[0].optionId,top.optionId);
  await button(expo,'Phản hồi về gợi ý (1)').click();
  await expo.getByRole('checkbox',{name:'Giá phù hợp'}).click();
  await button(expo,'Gửi phản hồi').scrollIntoViewIfNeeded();
  await button(expo,'Thu gọn').scrollIntoViewIfNeeded();
  await shot(expo,'03-expo-web-feedback');
  let failed;
  await expo.route('**/feedback',route=>{
    failed = route.request().postData();
    return route.fulfill({status:503,json:{message:'offline'}});
  },{times:1});
  await button(expo,'Gửi phản hồi').click();
  await button(expo,'Thử lại').waitFor();
  const second = response(expo,'/feedback');
  await button(expo,'Thử lại').click();
  assert.equal((await second).request().postData(),failed);
  assert.equal((await second).status(),201);
  await expo.getByText('Đã ghi nhận phản hồi của bạn.').waitFor();
  await button(expo,'Xem thay đổi sở thích').click();
  await expo.getByText(/điểm phần trăm/).first().waitFor();
  await expo.getByText(/Trước 52,50%.*Sau 57,25%/).waitFor();
  await shot(expo,'p2-learning');
  await button(expo,'Đóng thẻ sở thích').click();
  console.log('Expo Web LOW_PRICE 201',events.length,'impressions');
  return expo;
}

async function verifyOnWeb(web) {
  const learned = await send(web);
  assert.equal(learned[0].modelVersion,'adaptive-v2');
  assert.equal(learned[0].label,fresh);
  await web.locator('.pc-plan-reason').first().waitFor();
  await shot(web,'04-web-return');
  await button(web.getByRole('article',{name:fresh}),'Chọn phương án').click();
  await web.getByLabel('Giá cả phù hợp').check();
  const third = response(web,'/feedback');
  await button(web,'Gửi phản hồi').click();
  const saved = await third;
  assert.equal(saved.status(),201);
  assert.equal(saved.request().postDataJSON().optionId,learned[0].optionId);
  await web.getByText('Đã ghi nhận phản hồi của bạn.').waitFor();
  const final = await send(web);
  assert.equal(final[0].modelVersion,'adaptive-v2');
  assert.equal(final[1].label,fresh);
  await web.getByRole('article',{name:final[0].label}).waitFor();
  await web.waitForTimeout(550);
  await shot(web,'08-web-revision3');
}

async function catalogAndAdmin(expo) {
  current = expo;
  await button(expo,'Về tổng quan').click();
  await expo.getByText('Đặt lịch cho bé',{exact:true}).click();
  await expo.getByRole('radio',{name:/Mimi/}).click();
  const search = expo.getByLabel('Tìm dịch vụ đang hoạt động');
  await search.fill('Fresh Care');
  await expo.getByRole('radio',{name:'Combo',exact:true}).click();
  await expo.getByRole('checkbox',{name:/Combo tắm, tai và móng/}).click();
  await expo.getByText(/1 mục · 60 phút · 240.000 đ/).waitFor();
  await expo.getByRole('checkbox',{name:/Combo tắm, tai và móng/}).scrollIntoViewIfNeeded();
  await shot(expo,'06-expo-web-catalog');
  await search.fill('tam khu mui');
  await expo.getByRole('radio',{name:'Dịch vụ lẻ',exact:true}).click();
  await expo.getByRole('checkbox',{name:/Tắm khử mùi/}).click();
  await expo.getByText(/Trùng công việc với/).scrollIntoViewIfNeeded();
  await shot(expo,'07-expo-web-conflict');
  await expo.getByText('Thú cưng',{exact:true}).and(expo.locator(':not([inert] *)')).last().click();
  await expo.getByRole('button',{name:/Xem hồ sơ của bé/}).first().click();
  await expo.getByRole('button',{name:/Sở thích gợi ý/}).click();
  const prefs = expo.getByText(/Mức ảnh hưởng hiện tại dựa trên 3 phản hồi/);
  await prefs.scrollIntoViewIfNeeded();
  await expo.getByText('Giá cả · 61,53%',{exact:true}).waitFor();
  await shot(expo,'09-expo-preferences');
  await button(expo,'Tạm dừng cá nhân hóa').click();
  await button(expo,'Tiếp tục cá nhân hóa').click();
  await prefs.waitFor();
  await button(expo,'Hồ sơ cá nhân').and(expo.locator(':not([inert] *)')).click();
  await button(expo,'Đăng xuất').click();
  await expo.getByLabel('Email',{exact:true}).fill(process.env.CATALOG_SECOND);
  await expo.getByLabel('Mật khẩu',{exact:true}).fill(process.env.CATALOG_PASS);
  await button(expo,'Đăng nhập').click();
  const opened = response(expo,'/ai/booking-chat');
  await button(expo,'Trợ lý PetCare').and(expo.locator(':not([inert] *)')).click();
  assert.equal((await (await opened).json()).data.pendingFeedback,undefined);
  assert.equal(await expo.getByText(/Đã ghi nhận|Phản hồi về gợi ý|Mimi/).count(),0);
  const admin = await client(process.env.CATALOG_ADMIN);
  const overview = admin.waitForResponse(r => new URL(r.url()).pathname.endsWith('/ai/operations') && r.request().method() === 'GET');
  await button(admin,'Gợi ý & hệ thống').click();
  const metrics = (await (await overview).json()).data;
  assert.ok(metrics.daily.reduce((n,r) => n + r.feedback, 0) >= 3);
  assert.ok(metrics.recommendationEngine.calls >= 4);
  await admin.getByRole('heading',{name:'Từ gợi ý đến phản hồi'}).waitFor();
  await admin.locator('.pc-ops summary').click();
  await shot(admin,'p2-ops-live');
  await admin.getByText('Nhân sự',{exact:true}).first().click();
  await admin.getByRole('heading',{name:'Ca làm việc',exact:true}).waitFor();
  await button(admin,'Dịch vụ phụ trách').first().click();
  const skill = admin.getByLabel(fresh,{exact:true});
  const added = response(admin,'/skills');
  await skill.click();
  assert.ok((await added).ok());
  await admin.getByRole('checkbox',{name:fresh,checked:true}).waitFor();
  await skill.scrollIntoViewIfNeeded();
  await shot(admin,'05-admin-skill');
  const removed = admin.waitForResponse(r=>r.request().method()==='DELETE' && r.url().includes('/skills/'));
  await skill.click();
  assert.ok((await removed).ok());
  assert.deepEqual(errors,[]);
  console.log('Admin temporary skill add/remove, PASS');
}

async function oldMobileBooking() {
  const page = await client(process.env.CATALOG_CUSTOMER,true);
  const plans = await send(page,true);
  const picked = response(page,'/ai/booking-chat');
  await button(page,'Đặt lịch').nth(plans.findIndex(p=>p.label===fresh)).click();
  const body = (await picked).request().postDataJSON();
  assert.equal(body.action,'PLAN');
  assert.ok(body.choiceId && !body.recommendationId && !body.optionId);
  await page.getByLabel(legacy ? 'Tin nhắn cho trợ lý AI' : 'Tin nhắn cho trợ lý PetCare').fill('Ngày mai buổi sáng');
  await button(page,'Gửi tin nhắn').click();
  await page.getByText(/^Đến /).first().click();
  const confirm = button(page,'Xác nhận đặt lịch');
  await confirm.scrollIntoViewIfNeeded();
  await shot(page,'legacy-draft');
  const booked = response(page,'/ai/booking-chat');
  await confirm.click();
  assert.equal((await (await booked).json()).data.booking.totalAmount,240000);
  await button(page,'Xem lịch vừa đặt').waitFor();
  await shot(page,'legacy-confirmed');
}

try {
  await server.listen();
  if (legacy) await oldMobileBooking();
  else {
    const web = await client(process.env.CATALOG_CUSTOMER);
    await learnOnWeb(web);
    if (process.argv.includes('--android')) {
    const android = spawn(resolve('../.venv/Scripts/python.exe'),['-u','mobile/tests/expo_go.py','--learn'],{
      cwd:resolve('..'),stdio:'inherit',timeout:300000,
    });
    const [status] = await once(android,'exit');
    assert.equal(status,0);
    await verifyOnWeb(web);
    } else {
      const expo = await learnOnExpoWeb();
      await verifyOnWeb(web);
      await catalogAndAdmin(expo);
    }
  }
  assert.deepEqual(errors,[]);
} catch(error) {
  console.error(error.name, error.message.split('\n')[0], errors);
  if(current) await current.screenshot({path:failure, timeout:3000}).catch(()=>{});
  throw error;
} finally {
  await browser.close();
  await server.close();
}
