// Read-only browser checks. Start a dedicated Edge/Chrome with --remote-debugging-port=9223.
// Uses the local test customer; health/error fixtures are confined to this browser tab.
// Run: node scripts/check-customer-workspace.mjs [http://localhost:3001]
import assert from 'node:assert/strict';
import { readFile, mkdir, writeFile } from 'node:fs/promises';
import { setTimeout as delay } from 'node:timers/promises';

const base = process.argv.find(arg => /^https?:/.test(arg)) || 'http://localhost:3001';
const credentials = (await readFile('TAI_KHOAN_KIEM_THU.local.txt', 'utf8')).match(/Email:\s*(customer\.test@[^\s]+)\s*\r?\nMat khau:\s*([^\r\n]+)/i);
assert.ok(credentials, 'A local customer test account is required');
const login = await fetch('http://localhost:8000/api/v1/auth/login', { method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({email:credentials[1],password:credentials[2].trim()}) });
assert.equal(login.status,200,'test customer authentication');
const session=(await login.json()).data;
const page=await (await fetch('http://localhost:9223/json/new?about:blank',{method:'PUT'})).json();
const socket=new WebSocket(page.webSocketDebuggerUrl);
await new Promise((resolve,reject)=>{socket.onopen=resolve;socket.onerror=reject;});
let sequence=0;
const tasks=new Map(), errors=[];
socket.onmessage=event=>{
  const message=JSON.parse(event.data);
  if(message.id){const task=tasks.get(message.id);tasks.delete(message.id);message.error?task.reject(new Error(message.error.message)):task.resolve(message.result);}
  if(message.method==='Runtime.exceptionThrown') errors.push(message.params.exceptionDetails.exception?.description || message.params.exceptionDetails.text);
};
const cdp=(method,params={})=>new Promise((resolve,reject)=>{const id=++sequence;tasks.set(id,{resolve,reject});socket.send(JSON.stringify({id,method,params}));});
async function evaluate(expression){const result=await cdp('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(result.exceptionDetails) throw Error(result.exceptionDetails.exception?.description || result.exceptionDetails.text);return result.result.value;}
async function waitFor(expression){for(let i=0;i<100;i++){if(await evaluate(`Boolean(${expression})`)) return;await delay(150);}throw Error(`Timed out: ${expression}`);}
async function resize(width,height=1000){await cdp('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:false});await delay(150);}
async function capture(name,width=1440,height=1000){await resize(width,height);await evaluate('window.scrollTo(0,0)');await delay(300);const shot=await cdp('Page.captureScreenshot',{format:'png',captureBeyondViewport:true,clip:{x:0,y:0,width,height:await evaluate('document.querySelector("[role=dialog]") ? innerHeight : Math.max(innerHeight,document.documentElement.scrollHeight)'),scale:1}});await writeFile(`.impeccable/review/${name}.png`,Buffer.from(shot.data,'base64'));}
async function nav(id){await evaluate(`(()=>{const button=document.querySelector('.pc-sidebar .pc-nav button:nth-child(${id})');button.focus();button.click();})()`);await delay(400);}
async function input(selector,value){await evaluate(`(()=>{const el=document.querySelector(${JSON.stringify(selector)});el.focus();Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(el,${JSON.stringify(value)});el.dispatchEvent(new Event('input',{bubbles:true}));})()`);await delay(150);}
async function fits(name){for(const width of [320,390,768,1024,1440]){await resize(width);assert.equal(await evaluate('document.documentElement.scrollWidth <= innerWidth+1'),true,`${name}: horizontal overflow at ${width}`);}}
async function tab(shift=false){await cdp('Input.dispatchKeyEvent',{type:'keyDown',key:'Tab',code:'Tab',windowsVirtualKeyCode:9,modifiers:shift?8:0});await cdp('Input.dispatchKeyEvent',{type:'keyUp',key:'Tab',code:'Tab',windowsVirtualKeyCode:9});await delay(100);}
try{
  await cdp('Page.enable');await cdp('Runtime.enable');await mkdir('.impeccable/review',{recursive:true});
  await cdp('Page.navigate',{url:base});await waitFor('document.readyState === "complete"');
  await evaluate(`(()=>{const s=${JSON.stringify(session)};localStorage.setItem('accessToken',s.accessToken);localStorage.setItem('refreshToken',s.refreshToken);localStorage.setItem('user',JSON.stringify(s.user));})()`);
  await cdp('Page.navigate',{url:base+'/dashboard'});await waitFor('document.querySelector(".pc-welcome")');await evaluate('document.fonts.ready');
  await capture('workspace-overview-desktop');await capture('workspace-overview-phone',390,844);await fits('overview');
  const petName=await evaluate('document.querySelector(".pc-pet h3")?.textContent');
  assert.ok(petName,'test account needs at least one pet');
  await input('.pc-search input',petName);await waitFor('document.querySelector(".pc-search-results button")');
  await evaluate('document.querySelector(".pc-search-results button").click()');await waitFor('document.querySelector(".pc-health-grid")');
  assert.ok(await evaluate('document.querySelector(".pc-health-pet h2").textContent')===petName,'search opens the correct health profile');
  await fits('health');await capture('workspace-health-desktop');await capture('workspace-health-phone',390,844);
  await input('.pc-search input','no-match-839204');assert.match(await evaluate('document.querySelector(".pc-search-results").textContent'),/Không tìm thấy/);
  await cdp('Input.dispatchKeyEvent',{type:'keyDown',key:'Escape',code:'Escape'});await waitFor('!document.querySelector(".pc-search-results")');
  await input('.pc-search input','');
  await resize(390,844);await evaluate('document.querySelector(".pc-menu-toggle").click()');await waitFor('document.querySelector(".pc-menu-dialog")');
  await capture('workspace-menu-phone',390,844);await cdp('Input.dispatchKeyEvent',{type:'keyDown',key:'Escape',code:'Escape'});await waitFor('!document.querySelector(".pc-menu-dialog")');
  for(const [index,name] of [[2,'pets'],[3,'bookings'],[5,'invoices'],[6,'loyalty'],[7,'promotions'],[4,'services'],[9,'ai'],[10,'profile']]){
    await nav(index);await delay(500);await fits(name);await capture(`workspace-${name}-desktop`);await capture(`workspace-${name}-phone`,390,844);
  }
  await nav(2);await evaluate('document.querySelector(".pc-heading .pc-button").click()');await waitFor('document.querySelector("select[name=petSpecies]")');
  assert.deepEqual(await evaluate('Array.from(document.querySelector("select[name=petSpecies]").options).filter(o=>o.value).map(o=>o.value)'),['DOG','CAT']);
  await capture('workspace-pet-form-phone',390,844);await cdp('Input.dispatchKeyEvent',{type:'keyDown',key:'Escape',code:'Escape'});
  await nav(4);await waitFor('document.querySelector(".pc-service .pc-button")');await evaluate('document.querySelector(".pc-service .pc-button").click()');await waitFor('document.querySelector(".pc-steps")');
  assert.equal(await evaluate('document.querySelectorAll(".pc-choice-grid .pc-choice[aria-pressed=true]").length'),1,'service catalog preselects service');
  await capture('workspace-booking-step1-desktop');await capture('workspace-booking-step1-phone',390,844);
  await cdp('Input.dispatchKeyEvent',{type:'keyDown',key:'Escape',code:'Escape'});await waitFor('!document.querySelector(".pc-dialog")');
  await nav(3);await evaluate('document.querySelector(".pc-heading .pc-button").click()');await waitFor('document.querySelector(".pc-steps")');
  assert.equal(await evaluate('document.querySelector(".pc-dialog button[type=submit]").disabled'),true);
  await evaluate('document.querySelector(".pc-choice-grid .pc-choice").click()');
  await evaluate('document.querySelector(".pc-dialog .modal__close").focus()');await tab(true);
  assert.equal(await evaluate('document.activeElement === document.querySelector(".pc-dialog button[type=submit]")'),true,'newly enabled Continue must join modal keyboard boundary');
  await tab();assert.equal(await evaluate('document.activeElement === document.querySelector(".pc-dialog .modal__close")'),true);
  await evaluate('document.querySelector(".pc-dialog form").requestSubmit()');await waitFor('document.querySelector("input[name=bookingDate]")');await capture('workspace-booking-step2-phone',390,844);
  await evaluate('document.querySelector(".pc-dialog .modal__close").focus()');await tab(true);
  assert.equal(await evaluate('document.activeElement === document.querySelector(".pc-dialog .pc-form-actions button[type=button]")'),true,'disabled Continue must leave modal keyboard boundary after step change');
  await tab();assert.equal(await evaluate('document.activeElement === document.querySelector(".pc-dialog .modal__close")'),true);
  await evaluate(`(()=>{const original=window.fetch;window.fetch=async(url,options)=>{const parsed=new URL(url,location.href);let data;if(parsed.pathname.endsWith('/schedules/slots/available')){const date=parsed.searchParams.get('date');data={staff:[{staffId:'review-doctor',staffName:'BS. Kiểm thử',branchId:'review-branch',branchName:'Phòng khám kiểm thử',slots:[{slotId:'review-slot',available:true,startTime:date+'T09:00:00+07:00',endTime:date+'T09:30:00+07:00'}]}]};}else if(parsed.pathname.endsWith('/schedules/doctors/available'))data=[{staffId:'review-doctor',staffName:'BS. Kiểm thử',branchName:'Phòng khám kiểm thử',shiftStart:'08:00',shiftEnd:'17:00'}];else return original(url,options);return new Response(JSON.stringify({data}),{headers:{'Content-Type':'application/json'}});};const el=document.querySelector('input[name=bookingDate]');Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(el,new Date(Date.now()+2*86400000).toISOString().slice(0,10));el.dispatchEvent(new Event('input',{bubbles:true}));})()`);
  await waitFor('document.querySelector(".pc-slot-grid .pc-choice")');await evaluate('document.querySelector(".pc-slot-grid .pc-choice").click()');await waitFor('document.querySelector(".pc-choice .lucide-stethoscope")');
  assert.equal(await evaluate('document.querySelector(".pc-dialog").textContent.includes("🏥")'),false);
  await capture('workspace-booking-step2-doctors-phone',390,844);
  await evaluate('document.querySelector(".pc-dialog form").requestSubmit()');await waitFor('document.querySelector(".pc-summary-total")');await capture('workspace-booking-step3-phone',390,844);
  await cdp('Input.dispatchKeyEvent',{type:'keyDown',key:'Escape',code:'Escape'});
  // Fixture two health profiles and a failure, without creating or modifying any server data.
  await evaluate(`(()=>{const original=window.fetch;window.__healthFailure=false;window.fetch=async(url,options)=>{const path=new URL(url,location.href).pathname;if(path.includes('/medical/')){if(window.__healthFailure)return new Response(JSON.stringify({message:'Không tải được hồ sơ kiểm thử'}),{status:503,headers:{'Content-Type':'application/json'}});const data=path.includes('/vaccinations/')?[{id:'review-vaccine',vaccineName:'Vắc-xin ghi nhận kiểm thử',administeredDate:'2026-11-01',nextDueDate:'2026-11-20',vetName:'BS. Kiểm thử'}]:[{id:'review-record',visitDate:'2026-11-27',diagnosis:'Khám kiểm tra tai',treatment:'Điều trị theo chỉ định của bác sĩ',vetName:'BS. Kiểm thử',notes:'Giữ khô vùng tai, theo dõi và tái khám theo hẹn.'}];return new Response(JSON.stringify({data}),{headers:{'Content-Type':'application/json'}});}return original(url,options);};})()`);
  await nav(8);await waitFor('document.querySelector(".pc-vaccine")');await capture('workspace-health-fixture-desktop');await capture('workspace-health-fixture-phone',390,844);
  await evaluate('window.__healthFailure=true');await nav(2);await nav(8);await waitFor('document.querySelector("main [role=alert]")');
  assert.equal(await evaluate('!!document.querySelector(".pc-health-grid")'),false,'failed health request must hide stale records');
  await capture('workspace-health-error-phone',390,844);
  assert.deepEqual(errors,[],'runtime exceptions');
  console.log('PASS: live navigation, search, mobile menu/Escape, dog/cat form, service booking selection, health success/error fixtures, all layouts 320–1440px; no records saved.');
}finally{await cdp('Target.closeTarget',{targetId:page.id}).catch(()=>{});socket.close();}
