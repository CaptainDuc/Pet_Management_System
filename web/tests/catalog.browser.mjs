// Only called by CatalogExpansionIT on a disposable Spring Boot server.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { mkdir } from 'node:fs/promises';
import { createServer } from 'vite';

const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_CORE || 'playwright-core');
const api = process.env.PETCARE_TEST_BACKEND;
assert.match(api, /^http:\/\/127\.0\.0\.1:\d+$/);
const explain = process.argv.includes('--explain');
const output = explain ? '../logs/screenshots-6.0' : '../logs/run44/catalog';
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
  if (explain) {
    const overflow = await page.evaluate(() => [...document.querySelectorAll(
      'html,.pc-chat,[role=log],.pc-plan,.pc-learning,.pc-explanation,.modal__body,.pc-compare,.pc-weight'
    )].filter(el => el.scrollWidth > el.clientWidth + 1).map(el => el.className || el.tagName));
    assert.deepEqual(overflow, [], file);
  }
  if (!explain || process.env.PETCARE_SKIP_SCREENSHOTS !== '1')
    await page.screenshot({ path: output + '/' + file + '.png', animations:'disabled' });
};
async function sizes(page,name,focus) {
  for (const [width,height] of widths) {
    await page.setViewportSize({width,height});
    await page.waitForTimeout(160);
    if (focus) {
      const target = explain && width <= 760 ? focus.locator('.pc-learning-chart') : focus;
      await target.evaluate(el=>el.scrollIntoView({block:'center',behavior:'instant'}));
    }
    if (explain && !focus) {
      const dialog = await page.getByRole('dialog').boundingBox();
      const field = await page.locator('.pc-chat textarea').boundingBox();
      assert.ok(dialog.y + dialog.height <= field.y, 'composer at ' + width);
    }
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
async function explainOffers(page, send) {
  page.on('console', message => {
    if (message.type() === 'error' && !message.text().includes('Failed to load resource')) errors.push(message.text());
  });
  const basic = 'Combo cơ bản';
  const cases = [
    [basic, 85, 84.17, 'giá'], [fresh, 85.75, 84.50, 'thời gian thực hiện'],
    [fresh, 86.18, 86.05, 'thời gian thực hiện'], [basic, 87.45, 86.56, 'giá'],
  ];
  const chat = page.getByRole('log');
  const dialog = page.getByRole('dialog');
  const compare = button(page, 'So sánh phương án');
  const posts = [];
  page.on('request', r => {
    if (r.method() === 'POST' && r.postDataJSON()?.eventType !== 'DISPLAYED') posts.push(r.postDataJSON());
  });
  const inspect = async trigger => {
    const next = page.waitForResponse(r => r.url().endsWith('/explanation') && r.status() === 200);
    await trigger.click();
    const data = (await (await next).json()).data;
    await dialog.locator('.pc-difference').waitFor();
    return data;
  };
  const close = async () => {
    await page.keyboard.press('Escape');
    await dialog.waitFor({state:'detached'});
  };
  for (const [revision, [first, score, second, advantage]] of cases.entries()) {
    const reply = await send(question);
    await compare.waitFor();
    assert.equal(reply.choices.length, 3);
    assert.equal(reply.choices[0].label, first);
    const selected = reply.choices.find(c => c.label === fresh);
    const before = posts.length;
    await shot(page, ['01-plans','06-adaptive','09-revision2','10-revision3'][revision]);
    if (!revision) {
      await page.route('**/explanation', route => route.fulfill({status:503}), {times:1});
      await compare.click();
      await dialog.getByRole('alert').waitFor();
      await shot(page,'11-error');
      await inspect(button(dialog,'Thử lại'));
      await close();
    }
    for (const [i, choice] of reply.choices.entries()) {
      const why = button(page.getByRole('article',{name:choice.label,exact:true}), 'Vì sao được gợi ý?');
      await why.scrollIntoViewIfNeeded();
      const position = await chat.evaluate(el => el.scrollTop);
      const data = await inspect(why);
      assert.equal(data.recommendationId, choice.recommendationId);
      assert.equal(data.options[i].optionId, choice.optionId);
      assert.equal(data.options[i].rank, i+1);
      assert.equal(data.options[i].name, choice.label);
      assert.equal(data.needs.length,3);
      assert.match(await dialog.innerText(), /3\/3 nhu cầu/);
      if (!revision) assert.doesNotMatch(await dialog.innerText(), /đã học|phản hồi|bé từng/);
      if (!i) {
        assert.match(await dialog.innerText(), new RegExp('Lợi thế về ' + advantage));
        if (revision < 2) await shot(page, revision ? '07-why-adaptive' : '02-why-cold');
        await button(dialog,'Xem cách PetCare đánh giá').click();
        await dialog.locator('.pc-score-total').scrollIntoViewIfNeeded();
        if (revision === 1) {
          const text = await dialog.innerText();
          for (const n of ['85,75','26,25','19,50']) assert.ok(text.includes(n));
          await shot(page,'08-contributions');
        }
      }
      await close();
      assert.ok(await why.evaluate(el => el === document.activeElement));
      assert.ok(Math.abs(await chat.evaluate(el => el.scrollTop) - position) <= 1);
    }
    const data = await inspect(compare);
    assert.deepEqual(data.options.slice(0,2).map(o => o.score), [score,second]);
    const pair = data.comparisons[0];
    assert.equal(pair.priceDelta, first === fresh ? 40000 : -40000);
    assert.equal(pair.minutesDelta, first === fresh ? -30 : 30);
    if (revision === 1) assert.deepEqual([pair.pricePoints,pair.durationPoints,pair.scoreDelta],[-5.25,6.5,1.25]);
    assert.equal(data.comparisons.length,3);
    for (const [i, diff] of data.comparisons.entries()) {
      await dialog.getByRole('combobox').selectOption(String(i));
      const [a,b] = [diff.higherId,diff.lowerId].map(id => data.options.find(p => p.optionId === id));
      assert.equal(diff.priceDelta, a.totalPrice - b.totalPrice);
      assert.equal(diff.minutesDelta, a.durationMinutes - b.durationMinutes);
      assert.equal(Math.round(diff.scoreDelta * 100), Math.round((a.score - b.score) * 100));
      const text = await dialog.locator('.pc-compare').innerText();
      for (const item of [a,b]) {
        assert.ok(text.includes(item.name));
        for (const name of item.components) assert.ok(text.includes(name));
      }
    }
    await dialog.getByRole('combobox').selectOption('0');
    assert.match(await dialog.innerText(), /40\.000 ₫/);
    assert.match(await dialog.innerText(), /30 phút/);
    assert.match(await dialog.locator('.pc-compare').innerText(), /Cắt tỉa tạo kiểu/);
    if (!revision) {
      await sizes(page, '03-compare');
      await page.setViewportSize({width:360,height:800});
      await button(dialog,'Chọn hạng 2').scrollIntoViewIfNeeded();
      await shot(page,'03-compare-actions-360');
    }
    if (revision === 1) {
      await button(dialog, 'Chênh lệch điểm theo tiêu chí').click();
      await dialog.locator('.pc-point-diff').scrollIntoViewIfNeeded();
      assert.match(await dialog.innerText(), /-5,25/);
      await shot(page,'08-difference');
    }
    assert.equal(posts.length,before);
    if (revision === 3) { await close(); break; }
    const chosen = page.waitForResponse(r => r.url().endsWith('/ai/booking-chat'));
    await button(dialog, 'Chọn hạng ' + selected.rank).click();
    assert.equal((await (await chosen).json()).data.stage, 'DATE');
    const plan = posts.at(-1);
    assert.deepEqual([plan.action,plan.choiceId,plan.optionId,plan.recommendationId,plan.revision],
      ['PLAN',selected.id,selected.optionId,selected.recommendationId,reply.revision]);
    await page.getByLabel(revision ? 'Giá cả phù hợp' : 'Thời gian thực hiện ngắn').check();
    const submission = page.waitForResponse(r => r.url().endsWith('/feedback'));
    await button(page,'Gửi phản hồi').click();
    const feedback = await submission;
    assert.equal(feedback.status(),201);
    const response = (await feedback.json()).data;
    console.log('LEARNING ' + JSON.stringify(response));
    const card = page.locator('.pc-learning');
    await card.waitFor();
    assert.match(await card.innerText(),/Mimi/);
    if (!revision) {
      await shot(page,'04-feedback-360');
      await page.setViewportSize({width:1440,height:900});
      await card.scrollIntoViewIfNeeded();
      await shot(page,'04-feedback');
    }
    await button(card,'Xem thay đổi sở thích').click();
    assert.equal(await card.getByText('Tổng tỷ lệ có thể chênh lệch nhẹ do làm tròn.', {exact:true}).count(),
      revision === 2 ? 1 : 0);
    const changes = await card.locator('.pc-weight').allInnerTexts();
    assert.equal(changes.length,3);
    for (const [i, key] of ['price','duration','history'].entries()) {
      const row = response.learningSummary[key];
      for (const value of [row.beforePercent,row.afterPercent,Math.abs(row.deltaPoints)])
        assert.ok(changes[i].includes(value.toFixed(2).replace('.',',')), changes[i]);
      const bars = await card.locator('.pc-weight').nth(i).locator('.pc-weight-bars i')
        .evaluateAll(items => items.map(item => parseFloat(item.style.width)));
      assert.deepEqual(bars, [row.beforePercent, row.afterPercent]);
    }
    if (!revision) {
      assert.deepEqual([response.learningSummary.price, response.learningSummary.duration, response.learningSummary.history]
        .map(r => [r.beforePercent,r.afterPercent,r.deltaPoints]), [[58.33,52.5,-5.83],[25,32.5,7.5],[16.67,15,-1.67]]);
      await sizes(page,'05-learning',card);
    }
    await button(card,'Thu gọn').click();
    await button(card,'Đóng thẻ sở thích').click();
  }
  assert.equal(posts.length,10);
  assert.deepEqual(errors,[]);
}
let current;
async function run() {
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
  if (explain) {
    await explainOffers(page,send);
    await button(page,'Khảo sát').click();
    const study=page.getByRole('dialog');
    await study.getByRole('checkbox').check();
    await button(study,'Bắt đầu khảo sát').click();
    let explained = 0;
    for (const step of [1,2]) {
      await study.getByText('Tình huống '+step+' / 2').waitFor();
      await page.setViewportSize({width: step === 1 ? 360 : 1440, height:800});
      explained += await study.locator('.pc-difference').count();
      assert.equal(await study.evaluate(el=>el.scrollWidth <= el.clientWidth+1),true);
      await page.screenshot({path:'../services/backend/target/study-'+step+'.png'});
      for(const [name,value] of Object.entries({choice:2,reason:'UNSURE',clarity:3,satisfaction:4}))
        await study.locator('input[name="'+name+'"][value="'+value+'"]').check();
      await button(study,step===1?'Tiếp theo':'Gửi khảo sát').click();
    }
    assert.equal(explained,1);
    await button(study,'Rút câu trả lời').click();
    await button(study,'Xác nhận xóa').click();
    await button(study,'Bắt đầu khảo sát').waitFor();
    await page.keyboard.press('Escape');
    await page.goto(url+'?tab=pets');
    await button(page,'Sở thích gợi ý').first().click();
    const prefs=page.getByRole('dialog');
    await prefs.getByText(/dựa trên 3 phản hồi/).waitFor();
    await prefs.locator('summary').first().click();
    assert.equal(await prefs.locator('details').count(),3);
    for(const width of [1440,360]){
      await page.setViewportSize({width,height:800});
      assert.equal(await prefs.evaluate(el=>el.scrollWidth <= el.clientWidth+1),true);
      await page.screenshot({path:'../services/backend/target/preferences-'+width+'.png'});
    }
    await button(prefs,'Tạm dừng cá nhân hóa').click();
    await button(prefs,'Tiếp tục cá nhân hóa').click();
    await prefs.getByText(/dựa trên 3 phản hồi/).waitFor();
    await button(prefs,'Đặt lại sở thích').click();
    await button(prefs,'Giữ sở thích').click();
    await button(prefs,'Đặt lại sở thích').click();
    await button(prefs,'Xác nhận đặt lại').click();
    await prefs.getByText('Đã đặt lại sở thích.').waitFor();
    await prefs.getByText('58,33%',{exact:true}).waitFor();
    await page.keyboard.press('Escape');
    await prefs.waitFor({state:'hidden'});
    assert.deepEqual(errors,[]);
    return;
  }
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
  const adaptive=await send(question + ', sáng mai');
  assert.equal(adaptive.choices[0]?.modelVersion,'adaptive-v2');
  const available = adaptive.choices.find(c=>c.label===fresh).availability;
  assert.equal(available.staffCount, 1);
  const preview = page.getByRole('article',{name:fresh}).locator('.pc-plan-availability');
  await preview.getByText(/Sớm nhất 08:00/).waitFor();
  assert.ok((await preview.innerText()).includes(available.staffName));
  await preview.scrollIntoViewIfNeeded();
  await page.screenshot({ path:'../services/backend/target/schedule-live.png' });
  await page.locator('.pc-plan-reason').first().waitFor();
  await sizes(page,'03-adaptive',page.getByRole('article',{name:fresh}));
  const plan=page.waitForResponse(r=>r.url().endsWith('/ai/booking-chat') && r.request().postDataJSON()?.action==='PLAN');
  await pick.click();
  const selectedPlan = await plan;
  assert.equal(selectedPlan.status(),200);
  await page.locator('.pc-chat [role=log][aria-busy=false]').waitFor();
  const dates=(await selectedPlan.json()).data;
  assert.equal(dates.slots[0].startTime, available.earliest);
  assert.equal(dates.slots[0].staffName, available.staffName);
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
}

try {
  await run();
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
