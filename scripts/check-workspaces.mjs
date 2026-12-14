// Uses the local, Git-ignored account file. Passwords and tokens are never logged.
import assert from 'node:assert/strict';
import { readFile, mkdir, writeFile } from 'node:fs/promises';
import { setTimeout as delay } from 'node:timers/promises';

const base = 'http://localhost:3000';
const baseline = process.argv.includes('--baseline');
const credentials = await readFile('TAI_KHOAN_KIEM_THU.local.txt', 'utf8');
const accounts = [];
for (const block of credentials.split(/\r?\n\s*\r?\n/)) {
  const role = block.match(/\((CUSTOMER|ADMIN|OWNER|STAFF|VETERINARIAN)\)/)?.[1];
  const email = block.match(/^Email: (\S+@petcare\.invalid)\s*$/m)?.[1];
  const password = block.match(/^Mat khau: (\S+)\s*$/m)?.[1];
  if (role && email && password && !accounts.some(a => a.role === role)) accounts.push({role,email,password});
}
assert.equal(accounts.length, 5, 'Expected five local test accounts');
const cdpBase = 'http://127.0.0.1:' + (process.env.PETCARE_CDP_PORT || '9222');
const page = await (await fetch(cdpBase + '/json/new?about:blank', {method:'PUT'})).json();
const socket = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((resolve, reject) => { socket.onopen = resolve; socket.onerror = reject; });
let sequence = 0;
const pending = new Map();
const errors = [];
socket.onmessage = event => {
  const message = JSON.parse(event.data);
  if (message.method === 'Runtime.exceptionThrown') errors.push(message.params.exceptionDetails.exception?.description || message.params.exceptionDetails.text);
  if (message.id && pending.has(message.id)) {
    const {resolve, reject} = pending.get(message.id);
    pending.delete(message.id);
    if (message.error) reject(new Error(message.error.message)); else resolve(message.result);
  }
};
function cdp(method, params = {}) {
  return new Promise((resolve, reject) => {
    const id = ++sequence;
    pending.set(id, {resolve, reject});
    socket.send(JSON.stringify({id, method, params}));
  });
}
async function evaluate(expression) {
  const result = await cdp('Runtime.evaluate', {expression, returnByValue:true, awaitPromise:true});
  if (result.exceptionDetails) throw new Error('Browser interaction failed');
  return result.result.value;
}
async function waitFor(expression) {
  for (let i=0; i<120; i++) {
    try { if (await evaluate(expression)) return; } catch {}
    await delay(100);
  }
  throw new Error('Quá hạn khi chờ giao diện ' + expression);
}
async function fill(selector, value) {
  await evaluate(`(() => { const input=document.querySelector(${JSON.stringify(selector)}); Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(input,${JSON.stringify(value)}); input.dispatchEvent(new Event('input',{bubbles:true})); })()`);
}
async function navigate(path) {
  await cdp('Page.navigate', {url:base+path});
  await delay(350);
}
async function viewport(width, height) {
  await cdp('Emulation.setDeviceMetricsOverride', {width,height,deviceScaleFactor:1,mobile:width<760});
  await cdp('Emulation.setEmulatedMedia', {features:[{name:'prefers-color-scheme',value:'dark'},{name:'prefers-reduced-motion',value:'reduce'}]});
  await delay(200);
}
async function capture(name) {
  assert.equal(await evaluate('document.documentElement.scrollWidth <= innerWidth + 1'), true, name+': horizontal overflow');
  await mkdir('.impeccable/review', {recursive:true});
  const shot = await cdp('Page.captureScreenshot', {format:'png',captureBeyondViewport:false});
  await writeFile('.impeccable/review/'+name+'.png',Buffer.from(shot.data,'base64'));
}

async function verifyAccess(role) {
  const date = new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Ho_Chi_Minh'}).format(new Date());
  const paths = {
    CUSTOMER: ['/pets', '/analytics/dashboard'],
    ADMIN: ['/rbac/roles', '/ai/recommendations/options'],
    OWNER: ['/analytics/dashboard', '/rbac/roles'],
    STAFF: ['/bookings/queue?date='+date, '/analytics/dashboard'],
    VETERINARIAN: ['/bookings/queue/mine?date='+date, '/bookings/queue?date='+date],
  }[role];
  const results = await evaluate(`(async()=>{
    const headers = {Authorization: 'Bearer '+(sessionStorage.accessToken || localStorage.accessToken)};
    const get = path => fetch('/api/v1'+path,{headers});
    const me = (await (await get('/users/me')).json()).data;
    const codes = await Promise.all(${JSON.stringify([...paths, '/notifications/unread-count'])}.map(async path=>(await get(path)).status));
    return [me.roles, codes];
  })()`);
  assert.ok(results[0].includes(role),role+' sai vai trò đăng nhập');
  assert.deepEqual(results[1],[200,403,200],role+' kiểm tra quyền và thông báo');
}

try {
  await cdp('Page.enable');
  await cdp('Runtime.enable');
  await cdp('Network.enable');
  await cdp('Network.setBlockedURLs', {urls:['*://fonts.googleapis.com/*','*://fonts.gstatic.com/*']});
  await cdp('Network.setCacheDisabled', {cacheDisabled:true});
  await cdp('Page.addScriptToEvaluateOnNewDocument', {source:`window.__landingSeen=false;new MutationObserver(()=>{if(document.querySelector('header a[href="#bang-gia"]'))window.__landingSeen=true;}).observe(document,{childList:true,subtree:true});`});
  for (const account of accounts.filter(item => baseline ? item.role !== 'CUSTOMER' : true)) {
    console.log('Kiểm tra',account.role);
    await viewport(1440,1000);
    await navigate('/login');
    await evaluate('localStorage.clear();sessionStorage.clear()');
    await navigate('/login');
    await waitFor("!!document.querySelector('#login-email')");
    errors.length=0;
    await fill('#login-email',account.email);
    await fill('#login-password',account.password);
    await evaluate("document.querySelector('button[type=submit]').click()");
    if (account.role === 'CUSTOMER') {
      await waitFor("location.pathname==='/' && !!document.querySelector('a[href=\"/dashboard\"]')");
      await navigate('/dashboard');
      await waitFor("!!document.querySelector('.pc-nav') && !document.querySelector('.pc-work')");
      await waitFor("!!document.querySelector('.pc-welcome')");
      await verifyAccess(account.role);
      const count = await evaluate("document.querySelectorAll('.pc-sidebar .pc-nav button').length");
      assert.ok(count >= 11);
      for (const width of [1440,390]) {
        await viewport(width, width === 390 ? 844 : 1000);
        for (let i=0; i<count; i++) {
          if (width === 390) {
            await evaluate("document.querySelector('.pc-menu-toggle').click()");
            await waitFor("!!document.querySelector('.pc-menu-dialog .pc-nav')");
          }
          const selector = width === 390 ? '.pc-menu-dialog' : '.pc-sidebar';
          await evaluate(`document.querySelectorAll('${selector} .pc-nav button')[${i}].click()`);
          await waitFor(`document.querySelectorAll('.pc-sidebar .pc-nav button')[${i}].getAttribute('aria-current')==='page' && !document.querySelector('.pc-menu-dialog')`);
          await delay(250);
          assert.equal(await evaluate('document.documentElement.scrollWidth <= innerWidth + 1'),true,`CUSTOMER mục ${i+1} tràn ngang ở ${width}px`);
        }
      }
      await viewport(1440,1000);
      await evaluate(`document.querySelector('.pc-sidebar [aria-label="Đăng xuất"]').click()`);
      await waitFor("location.pathname==='/' && !!document.querySelector('a[href=\"/login\"]')");
      assert.deepEqual(errors,[],'Customer runtime errors');
      console.log('PASS: CUSTOMER',count,'mục ở hai độ rộng và đăng xuất');
      continue;
    }
    await waitFor("location.pathname==='/dashboard' && !!document.querySelector('main')");
    await delay(350);
    if (baseline) { await capture('workspace-before-'+account.role.toLowerCase()); continue; }
    assert.equal(await evaluate('window.__landingSeen'),false,account.role+': landing appeared after login');
    await waitFor("!!document.querySelector('.pc-work')");
    await verifyAccess(account.role);
    assert.equal(await evaluate("getComputedStyle(document.querySelector('.pc-work')).backgroundColor"),'rgb(246, 248, 252)');
    const tabs = await evaluate("[...document.querySelectorAll('.pc-nav button')].map(button=>button.textContent)");
    if (account.role === 'ADMIN') {
      await waitFor("!!document.querySelector('input[aria-label=\"Tìm tài khoản\"]')");
      await fill('input[aria-label="Tìm tài khoản"]','owner.test@petcare.invalid');
      await waitFor("document.querySelector('table')?.textContent.includes('owner.test@petcare.invalid') && !document.querySelector('table')?.textContent.includes('staff.test@petcare.invalid')");
      await fill('input[aria-label="Tìm tài khoản"]','');
    }
    await capture('workspace-'+account.role.toLowerCase()+'-desktop');
    if (account.role === 'STAFF') {
      const label = 'Tiếp đón khách vãng lai';
      await evaluate(`[...document.querySelectorAll('main button')].find(button=>button.textContent.trim()===${JSON.stringify(label)}).click()`);
      await waitFor("!!document.querySelector('[role=dialog]')");
      assert.equal(await evaluate("getComputedStyle(document.querySelector('[role=dialog]')).backgroundColor"),'rgb(255, 255, 255)');
      assert.equal(await evaluate("document.querySelector('[role=dialog]').getBoundingClientRect().width <= 680"),true,'Workspace dialog must stay bounded');
      await capture('workspace-'+account.role.toLowerCase()+'-form-desktop');
      await viewport(390,844);
      await capture('workspace-'+account.role.toLowerCase()+'-form-mobile');
      await evaluate("document.querySelector('[role=dialog] .modal__close').click()");
      await viewport(1440,1000);
    }
    for (let index=0; index<tabs.length; index++) {
      await evaluate(`document.querySelectorAll('.pc-nav button')[${index}].click()`);
      await waitFor(`document.querySelector('main h1')?.textContent === ${JSON.stringify(tabs[index])}`);
      await delay(150);
      assert.equal(await evaluate('document.documentElement.scrollWidth <= innerWidth + 1'),true,account.role+': '+tabs[index]+' overflows');
    }
    await evaluate("document.querySelector('.pc-nav button').click()");
    await viewport(390,844);
    await capture('workspace-'+account.role.toLowerCase()+'-mobile');
    for (let index=1; index<tabs.length; index++) {
      await evaluate("document.querySelector('.pc-work-menu').click()");
      await waitFor("!!document.querySelector('.pc-menu-dialog .pc-nav')");
      await evaluate(`document.querySelectorAll('.pc-menu-dialog .pc-nav button')[${index}].click()`);
      await delay(180);
      await waitFor(`!document.querySelector('.pc-menu-dialog') && document.querySelector('main h1')?.textContent === ${JSON.stringify(tabs[index])}`);
      assert.equal(await evaluate('document.documentElement.scrollWidth <= innerWidth + 1'),true,account.role+': mobile '+tabs[index]+' overflows');
      if (account.role === 'ADMIN' && index === 2) await capture('workspace-admin-permissions-mobile');
    }
    await evaluate("document.querySelector('.pc-work-menu').click()");
    await waitFor("!!document.querySelector('.pc-menu-dialog .pc-nav')");
    await capture('workspace-'+account.role.toLowerCase()+'-menu');
    await evaluate("document.querySelectorAll('.pc-nav button')[document.querySelectorAll('.pc-nav button').length-1].click()");
    await waitFor("!document.querySelector('.pc-menu-dialog')");
    await viewport(1440,1000);
    await navigate('/');
    await waitFor("location.pathname==='/dashboard' && !!document.querySelector('.pc-work')");
    assert.equal(await evaluate('window.__landingSeen'),false,account.role+': saved session showed landing');
    await navigate('/dashboard');
    await waitFor("!!document.querySelector('.pc-work')");
    assert.deepEqual(errors,[],account.role+': runtime error');
    await evaluate("document.querySelector('.pc-sidebar-bottom .pc-text-button').click()");
    await waitFor("location.pathname==='/login' && !!document.querySelector('#login-email')");
    console.log('PASS:',account.role,tabs.length,'mục, trình đơn di động, lưu phiên và đăng xuất');
  }
  if (!baseline) assert.deepEqual(errors,[],'Customer runtime errors');
} finally {
  await cdp('Target.closeTarget',{targetId:page.id}).catch(()=>{});
  socket.close();
}
