// Read-only UI check; dedicated Chrome/Edge CDP at9223 and local customer credentials required.
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {setTimeout as delay} from 'node:timers/promises';
const base=process.argv.find(s=>/^https?:/.test(s))||'http://localhost:3001';
const page=await(await fetch('http://localhost:9223/json/new?about:blank',{method:'PUT'})).json();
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
 assert.match(await js('document.querySelector("#danh-gia").textContent'),/minh họa giao diện/);
 assert.equal(await js('document.querySelectorAll("#danh-gia figure").length'),3);
 assert.match(await js('Array.from(document.querySelectorAll("#tai-nha a")).find(a=>a.textContent.includes("Tư vấn dịch vụ")).href'),/^tel:/);
 await js('document.querySelector("#combo article a").click()');await wait('document.querySelector("#login-email")');
 assert.ok(await js('new URLSearchParams(location.search).get("next")?.includes("Combo")'),'guest booking preserves combo through login');
 const creds=(await readFile('TAI_KHOAN_KIEM_THU.local.txt','utf8')).match(/Email:\s*(customer\.test@[^\s]+)\s*\r?\nMat khau:\s*([^\r\n]+)/i);assert.ok(creds);
 await set('input[name=email]',creds[1]);await set('input[name=password]',creds[2].trim());await js('document.querySelector("input[name=email]").form.requestSubmit()');
 await wait('document.querySelector(".pc-steps")');
 assert.equal(await js('document.querySelector(".pc-choice[aria-pressed=true]").querySelector("strong").textContent'),'Combo cơ bản');
 await cdp('Input.dispatchKeyEvent',{type:'keyDown',key:'Escape',code:'Escape'});
 await go('/');await wait('document.querySelector("#combo")');await js('document.querySelectorAll("#combo article a")[2].click()');await wait('document.querySelector(".pc-steps")');
 assert.equal(await js('document.querySelector(".pc-choice[aria-pressed=true] strong").textContent'),'Combo cao cấp');
 await go('/');await wait('document.querySelector("header button")');await js('Array.from(document.querySelectorAll("header button")).find(b=>b.textContent.includes("Hỏi AI")).click()');await wait(`document.querySelector('[aria-label="Đóng trợ lý AI"]')`);
 await cdp('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:false});await js(`document.querySelector('[aria-label="Đóng trợ lý AI"]').click()`);await js(`document.querySelector('[aria-label="Mở menu"]').click()`);
 assert.equal(await js(`document.querySelector('[aria-label="Mở menu"]').getAttribute('aria-expanded')`),'true');
 assert.deepEqual(errors,[]);console.log('PASS: anchors, explicit mock reviews, guest login return, combo preselection, authenticated booking, AI opener and mobile menu; no booking submitted.');
}finally{await cdp('Target.closeTarget',{targetId:page.id}).catch(()=>{});socket.close();}
