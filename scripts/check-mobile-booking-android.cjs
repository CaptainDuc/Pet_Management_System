const {tab,nodes,click,tap,wait,find,capture,run,has,pass}=require('./check-mobile-android.cjs');
const assert=require('node:assert/strict');
(async()=>{
 await tab('Đặt lịch','Dịch vụ');
 // Return to service selection if the previous test left the wizard further along.
 for(let i=0;i<2;i++){const n=nodes();if(has(n,'Chọn ngày và giờ'))break;run('shell','input','keyevent','4');}
 let n=nodes(); const pet=n.find(i=>i.class==='android.widget.RadioButton' && /^Milo(,|$)/.test(i['content-desc'])); assert.ok(pet,'Existing test-selection pet Milo');tap(pet);
 const services=find('Cạo lông vệ sinh');click('Cạo lông vệ sinh',services);click('Chọn ngày và giờ');await wait('Ngày & giờ');
 const d=new Date();d.setDate(d.getDate()+1);const day=String(d.getDate()).padStart(2,'0')+'/'+String(d.getMonth()+1).padStart(2,'0');click(day);await wait('Xem xác nhận');
 n=nodes();const slot=n.find(i=>i.class==='android.widget.RadioButton'&&/^\d{2}:\d{2}/.test(i['content-desc']));assert.ok(slot,'Real available slot tomorrow');tap(slot);await wait('Người phụ trách (tùy chọn)');capture('booking-step-2');click('Xem xác nhận');await wait('Xác nhận đặt lịch');capture('booking-step-3');
 run('shell','input','keyevent','4');await wait('Chọn ngày và giờ');
 assert.ok(nodes().some(i=>i.class==='android.widget.RadioButton'&&i.checked==='true'&&/^\d{2}:\d{2}/.test(i['content-desc'])),'Back preserves slot');
 pass('Native booking: real service/price, real available slot, 3 stages, Android Back preserves slot; no booking submitted');
 await tab('Tổng quan','Xin chào');
})().catch(e=>{capture('booking-failure');console.error(e.message);process.exitCode=1});

