// Only called by CatalogExpansionIT on a disposable Spring Boot server.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { mkdir } from 'node:fs/promises';
import { createServer } from 'vite';

const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_CORE || 'playwright-core');
const api = process.env.PETCARE_TEST_BACKEND;
assert.match(api, /^http:\/\/127\.0\.0\.1:\d+$/);
const output = '../logs/run44/catalog';
await mkdir(output, { recursive: true });
const browser = await chromium.launch();
const server = await createServer({
  server: { host: '127.0.0.1', port: 0 },
  define: Object.fromEntries(['VITE_API_URL','VITE_NOTIFICATION_URL','VITE_PAYMENT_URL']
    .map(key => ['import.meta.env.' + key, '"/api/v1"'])),
});
const errors = [];
const widths = [[1440,900],[1366,768],[768,1024],[390,844],[360,800]];
const button = (root,name) => root.getByRole('button',{name,exact:true});
const shot = async (page,file) => {
  await page.evaluate(() => document.fonts.ready);
  await page.screenshot({ path: output + '/' + file + '.png', animations:'disabled' });
};
async function sizes(page,name,focus) {
  for (const [width,height] of widths) {
    await page.setViewportSize({width,height});
    await page.waitForTimeout(160);
    if (focus) await focus.evaluate(el=>el.scrollIntoView({block:'center',behavior:'instant'}));
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
    assert.ok(overflow <= 1, name + ' overflow ' + width + ' by ' + overflow);
    await shot(page,name+'-'+width);
  }
  await page.setViewportSize({width:1440,height:900});
}
async function open(email) {
  assert.match(email, /^user\d+@test\.petcare\.vn$/);
  const login = await fetch(api + '/api/v1/auth/login', {method:'POST',headers:{'Content-Type':'application/json'},
    body:JSON.stringify({email,password:process.env.CATALOG_PASS})});
  assert.equal(login.status,200);
  const session = (await login.json()).data;
  const page = await browser.newPage({viewport:{width:1440,height:900},locale:'vi-VN',reducedMotion:'reduce'});
  page.setDefaultTimeout(18000);
  page.on('pageerror',e=>errors.push(e.message));
  await page.addInitScript(({user,accessToken,refreshToken})=>{
    sessionStorage.setItem('accessToken',accessToken);
    sessionStorage.setItem('user',JSON.stringify(user));
    if(refreshToken) sessionStorage.setItem('refreshToken',refreshToken);
  },session);
  await page.route('**/*',async route=>{
    const url = new URL(route.request().url());
    if (url.origin !== new URL(server.resolvedUrls.local[0]).origin) return route.abort();
    if (!url.pathname.startsWith('/api/v1/')) return route.continue();
    if (url.pathname.startsWith('/api/v1/notifications/'))
      return route.fulfill({json:{status:200,success:true,data:{count:0}}});
    assert.ok(!url.pathname.includes('/payments'));
    const response=await route.fetch({url:api+url.pathname+url.search});
    if(!response.ok()) errors.push(response.status()+' '+url.pathname);
    await route.fulfill({response});
  });
  return {page,session};
}

const fresh='Combo tắm, tai và móng';
const question='Gợi ý tắm vệ sinh, vệ sinh tai và cắt và mài móng, ngân sách 400000 đồng, tối đa 120 phút';
let current;
try {
  await server.listen();
  const url=server.resolvedUrls.local[0]+'dashboard';
  const {page,session}=await open(process.env.CATALOG_CUSTOMER);
  current=page;
  await page.goto(url+'?tab=ai-chat');
  const send=async text=>{
    const field=page.locator('.pc-chat textarea');
    const result=page.waitForResponse(r=>r.url().endsWith('/ai/booking-chat') && r.request().postDataJSON()?.message===text);
    await field.fill(text);
    await field.press('Enter');
    const response=await result;
    assert.equal(response.status(),200);
    const data=(await response.json()).data;
    console.log('chat',data.stage,data.choices.map(c=>c.label),data.choices[0]?.modelVersion);
    await field.blur();
    return data;
  };
  await page.locator('.pc-chat [role=log][aria-busy=false] p').first().waitFor();
  const cold=await send(question);
  assert.equal(cold.choices[0]?.modelVersion,'knowledge-based-v1');
  const selected=cold.choices.find(c=>c.label===fresh);
  assert.ok(selected);
  const pick=button(page.getByRole('article',{name:fresh}),'Chọn phương án');
  await pick.waitFor();
  await shot(page,'01-cold');
  await pick.click();
  const feedback=button(page,'Gửi phản hồi');
  await feedback.waitFor();
  await page.getByLabel('Thời gian thực hiện ngắn').check();
  await shot(page,'02-feedback');
  const response=page.waitForResponse(r=>r.url().endsWith('/feedback'));
  await feedback.click();
  assert.equal((await response).status(),201);
  await page.getByText('Đã ghi nhận phản hồi của bạn.',{exact:true}).waitFor();
  const retry=await fetch(api+'/api/v1/ai/recommendations/'+selected.recommendationId+'/feedback',{
    method:'POST',headers:{Authorization:'Bearer '+session.accessToken,'Content-Type':'application/json'},
    body:JSON.stringify({optionId:selected.optionId,reasons:['SHORT_DURATION']})});
  assert.equal(retry.status,200);
  assert.equal((await retry.json()).data.duplicate,true);
  const adaptive=await send(question);
  assert.equal(adaptive.choices[0]?.modelVersion,'adaptive-v2');
  await page.locator('.pc-plan-reason').first().waitFor();
  await sizes(page,'03-adaptive',page.getByRole('article',{name:fresh}));
  const plan=page.waitForResponse(r=>r.url().endsWith('/ai/booking-chat') && r.request().postDataJSON()?.action==='PLAN');
  await pick.click();
  assert.equal((await plan).status(),200);
  await page.locator('.pc-chat [role=log][aria-busy=false]').waitFor();
  const dates=await send('Ngày mai buổi sáng');
  assert.ok(dates.slots.length);
  await page.getByLabel('Giờ còn trống').waitFor();
  await shot(page,'04-booking');
  await page.goto(url+'?tab=services');
  const cards=page.locator('.pc-service-grid article');
  await cards.first().waitFor();
  assert.equal(await cards.count(),18);
  await sizes(page,'05-services',cards.filter({hasText:'Tắm nhanh và sấy'}));
  await page.getByRole('button',{name:/Chăm sóc combo/}).click();
  const pack=cards.filter({hasText:fresh});
  await pack.waitFor();
  assert.equal(await cards.count(),12);
  assert.match(await pack.innerText(),/Tắm vệ sinh/);
  await sizes(page,'06-packages',pack);
  await button(pack,'Đặt lịch').click();
  await page.getByPlaceholder('Tên dịch vụ hoặc Combo').fill('Tắm khử mùi');
  await page.locator('.pc-service-choice').filter({hasText:'Tắm khử mùi'}).first().click();
  await page.getByText(/trùng công việc với/).waitFor();
  await shot(page,'07-conflict');
  await page.close();

  const admin=(await open(process.env.CATALOG_ADMIN)).page;
  current=admin;
  await admin.goto(url);
  await admin.getByText('Dịch vụ & bảng giá',{exact:true}).first().click();
  const search=admin.getByPlaceholder('Tên dịch vụ, gói hoặc mô tả');
  await search.fill('Fresh Care');
  await admin.getByRole('combobox',{name:'Danh mục',exact:true}).selectOption({label:'Combo chăm sóc'});
  const edit=button(admin,'Sửa '+fresh);
  await edit.waitFor();
  await sizes(admin,'08-admin',edit.locator('xpath=ancestor::tr'));
  await admin.getByRole('combobox',{name:'Trạng thái'}).selectOption('inactive');
  await edit.waitFor({state:'hidden'});
  await admin.getByRole('combobox',{name:'Trạng thái'}).selectOption('all');
  await edit.click();
  await admin.getByLabel('Tắm nhanh và sấy',{exact:true}).check();
  await admin.locator('form:has(input[type=checkbox]) button[type=submit]').click();
  const alert=admin.getByRole('alert').filter({hasText:/trùng công việc/}).first();
  await alert.waitFor();
  await alert.scrollIntoViewIfNeeded();
  await shot(admin,'09-admin-validation');
  assert.deepEqual(errors,[]);
  console.log('PASS catalog browser');
} catch(error) {
  if (current && !current.isClosed()) {
    const body=await current.locator('body').innerText().catch(()=>'');
    console.error(body.slice(-1000));
    await current.screenshot({path:'../services/backend/target/catalog42-failure.png'}).catch(()=>{});
  }
  throw error;
} finally {
  await browser.close();
  await server.close();
}
