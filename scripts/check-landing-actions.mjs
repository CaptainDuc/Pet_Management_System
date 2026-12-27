// Read-only UI check; dedicated Chrome/Edge CDP at9223 and local customer credentials required.
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {setTimeout as delay} from 'node:timers/promises';
const base=process.argv.find(s=>/^https?:/.test(s))||'http://localhost:3000';
const cdpBase='http://127.0.0.1:'+(process.env.PETCARE_CDP_PORT||'9223');
const page=await(await fetch(cdpBase+'/json/new?about:blank',{method:'PUT'})).json();
const socket=new WebSocket(page.webSocketDebuggerUrl);await new Promise((resolve,reject)=>{socket.onopen=resolve;socket.onerror=reject;});
let id=0;const pending=new Map(),errors=[];
socket.onmessage=e=>{const m=JSON.parse(e.data);if(m.id){const t=pending.get(m.id);pending.delete(m.id);m.error?t.reject(Error(m.error.message)):t.resolve(m.result);}if(m.method==='Runtime.exceptionThrown')errors.push(m.params.exceptionDetails.exception?.description||m.params.exceptionDetails.text);};
const cdp=(method,params={})=>new Promise((resolve,reject)=>{const n=++id;pending.set(n,{resolve,reject});socket.send(JSON.stringify({id:n,method,params}));});
async function js(expression){const r=await cdp('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw Error(r.exceptionDetails.exception?.description||r.exceptionDetails.text);return r.result.value;}
async function wait(expression){for(let n=0;n<150;n++){if(await js(`Boolean(${expression})`))return;await delay(100);}throw Error('Timeout: '+expression);}
async function go(path){await cdp('Page.navigate',{url:base+path});await wait('document.readyState === "complete"');}
async function set(selector,value){await wait(`document.querySelector(${JSON.stringify(selector)})?.tagName === 'INPUT'`);await js(`(()=>{const e=document.querySelector(${JSON.stringify(selector)});Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(e,${JSON.stringify(value)});e.dispatchEvent(new Event('input',{bubbles:true}));})()`);}
try{
 await cdp('Page.enable');await cdp('Runtime.enable');await go('/');await js('localStorage.clear();sessionStorage.clear()');await go('/');await wait('document.querySelector("#combo")');
 assert.equal(await js(`Array.from(document.querySelectorAll('a')).filter(a=>a.getAttribute('href')?.startsWith('#')&&!document.getElementById(a.hash.slice(1))).length`),0,'all anchor targets exist');
 await wait('document.querySelector("#combo article a") && !document.querySelector("#danh-gia").textContent.includes("Đang tải")');
 const reviews=(await (await fetch('http://localhost:8000/api/v1/reviews/public')).json()).data;
 assert.equal(await js('document.querySelectorAll("#danh-gia figure").length'),reviews.recent.length);
 if (!reviews.summary.count) assert.match(await js('document.querySelector("#danh-gia").textContent'),/Chưa có đánh giá công khai/);
 assert.doesNotMatch(await js('document.body.innerText'),/minh họa|Giá mẫu để kiểm thử|3\.000\+|combo #\d/i);
 const counts=await js('[...document.querySelectorAll("#dich-vu section")].map(group=>group.querySelectorAll("article").length)');
 const catalog=(await (await fetch('http://localhost:8000/api/v1/services?size=1')).json()).data;
 assert.equal(counts[0]+counts[1],catalog.totalElements);
 const chosenName=await js('document.querySelector("#combo article h4").textContent');
 const chosenId=await js('new URL(document.querySelector("#combo article a").href).searchParams.get("serviceId")');
 await js('document.querySelector("#combo article a").click()');await wait('location.pathname === "/login" && document.querySelector("#login-email")');
 assert.ok(await js(`new URLSearchParams(location.search).get("next")?.includes(${JSON.stringify(chosenId)})`),'guest booking preserves combo through login');
 const creds=(await readFile('TAI_KHOAN_KIEM_THU.local.txt','utf8')).match(/Email:\s*(customer\.test@[^\s]+)\s*\r?\nMat khau:\s*([^\r\n]+)/i);assert.ok(creds);
 await set('input[name=email]',creds[1]);await set('input[name=password]',creds[2].trim());await js('document.querySelector("input[name=email]").form.requestSubmit()');
 await wait('document.querySelector(".pc-steps")');
 assert.equal(await js('document.querySelector(".pc-choice[aria-pressed=true] strong").textContent'),chosenName);
 assert.deepEqual(await js('[...document.querySelectorAll(".pc-form section")].map(group=>group.querySelectorAll(".pc-service-choice").length)'),counts);
 await set('.pc-form input[type=search]',chosenName);
 await wait('document.querySelectorAll(".pc-form section").length===1');
 assert.equal(await js('document.querySelector(".pc-form section h3").textContent'),'Combo');
 assert.doesNotMatch(await js('document.querySelector(".pc-form").textContent'),/\[demo\]|giá mẫu để kiểm thử/i);
 await cdp('Input.dispatchKeyEvent',{type:'keyDown',key:'Escape',code:'Escape'});
 await go('/');await wait('document.querySelector("#bang-gia article a")');
 const basicName=await js('document.querySelector("#bang-gia article h4").textContent');
 await js('document.querySelector("#bang-gia article a").click()');await wait('document.querySelector(".pc-steps")');
 assert.equal(await js('document.querySelector(".pc-choice[aria-pressed=true] strong").textContent'),basicName);
 await go('/dashboard?tab=services');await wait('document.querySelector(".pc-service-grid")');
 const groupButtons='[...document.querySelectorAll(".pc-segments button")]';
 assert.deepEqual(await js(`${groupButtons}.map(b=>b.textContent.trim())`),[`Chăm sóc cơ bản (${counts[0]})`,`Chăm sóc combo (${counts[1]})`]);
 assert.equal(await js('document.querySelectorAll(".pc-service").length'),counts[0]);
 const basics=await js('[...document.querySelectorAll(".pc-service h2")].map(h=>h.textContent)');
 assert.ok(basics.includes('Vệ sinh & nhổ lông tai') && !basics.includes('Vệ sinh tai'));
 await js(`${groupButtons}[1].click()`);await wait(`${groupButtons}[1].getAttribute('aria-pressed')==='true'`);
 assert.equal(await js('document.querySelectorAll(".pc-service").length'),counts[1]);
 const comboName=await js('document.querySelector(".pc-service h2").textContent');
 await js('document.querySelector(".pc-service button").click()');await wait('document.querySelector(".pc-choice[aria-pressed=true]")');
 assert.equal(await js('document.querySelector(".pc-choice[aria-pressed=true] strong").textContent'),comboName);
 await go('/');await wait('document.querySelector("header button")');
 assert.equal(await js(`document.querySelector('header a[aria-label="Mở trợ lý PetCare"]').getAttribute('href')`),'/dashboard?tab=ai-chat');
 await cdp('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:false});await js(`document.querySelector('[aria-label="Mở menu"]').click()`);
 assert.equal(await js('document.documentElement.scrollWidth <= innerWidth'),true);
 assert.equal(await js(`document.querySelector('[aria-label="Mở menu"]').getAttribute('aria-expanded')`),'true');
 assert.deepEqual(errors,[]);console.log('PASS: live catalog and reviews, grouped booking, search, guest and customer preselection, AI link and mobile menu.');
}finally{await cdp('Target.closeTarget',{targetId:page.id}).catch(()=>{});socket.close();}
