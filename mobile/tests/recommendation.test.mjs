import { test } from 'node:test';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { chatRequest, createExposureTracker } from '../src/recommendationTracking.js';
import { planTracking, feedbackFailure, mergePrompts, feedbackReceived, canRefine, priorities, planAvailability } from '../../web/src/components/recommendation.js';

const option = { recommendationId:randomUUID(), optionId:randomUUID() };
const box = { y:100, height:500, width:300 };
const ack = { ...option, duplicate:false, recordedAt:new Date().toISOString(), eventType:'DISPLAYED' };
const card = { action:'PLAN', id:randomUUID(), ...option, rank:1, modelVersion:'adaptive-v2', feedbackEligible:false };
const flush = () => new Promise(resolve => setImmediate(resolve));

test('Visible half window, dwell, blur, scroll, duplicate, account and unmount',async t => {
  t.mock.timers.enable({ apis:['setTimeout'] });
  const requests=[];
  const post=async (url,body)=>{ requests.push([url,body]); return ack; };
  const a=createExposureTracker(post);
  const tick=async ms=>{ t.mock.timers.tick(ms); await flush(); };
  a.layout(option,box);
  a.viewport(0,180);
  a.enable(true);
  await tick(400);
  a.viewport(120,180);
  await tick(280);
  a.enable(false);
  await tick(900);
  assert.equal(requests.length,0);
  a.enable(true);
  await tick(350);
  a.layout(option,box);
  a.viewport(800,180);
  a.viewport(120,180);
  await tick(1000);
  assert.deepEqual(requests,[[`/ai/recommendations/${option.recommendationId}/events`,{eventType:'DISPLAYED',optionId:option.optionId}]]);
  a.stop();
  const b=createExposureTracker(post);
  b.layout(option,box);
  b.enable(true);
  b.viewport(100,180);
  await tick(400);
  assert.equal(requests.length,2);
  b.layout({...option,optionId:randomUUID()},box);
  b.stop();
  await tick(1000);
  assert.equal(requests.length,2);
});

test('Transient failures only retry while visible, HTTP 4xx stops, cap is three',async t=>{
  t.mock.timers.enable({apis:['setTimeout']});
  for(const status of [403,503,undefined]) {
    let calls=0;
    const a=createExposureTracker(async()=>{calls++; throw {status};});
    a.enable(true); a.viewport(200,200); a.layout(option,box);
    t.mock.timers.tick(350); await flush();
    a.viewport(800,200); t.mock.timers.tick(3000); await flush();
    assert.equal(calls,1);
    a.viewport(100,200);
    for(let i=0;i<4;i++) { t.mock.timers.tick(3000); await flush(); }
    assert.equal(calls,status===403?1:3);
    a.stop();
  }
});

test('PLAN DTO and legacy compatibility, no priority field or ranking change',()=>{
  const reply = {conversationId:randomUUID(),revision:8,stage:'ADVICE',petId:randomUUID(),choices:[card]};
  const body=chatRequest(reply,'retry','PLAN','Chọn',card.id,undefined,planTracking(card,[card]));
  assert.deepEqual(JSON.parse(JSON.stringify(body)),{conversationId:reply.conversationId,revision:8,requestId:'retry',action:'PLAN',message:'Chọn',choiceId:card.id,...option});
  const old={action:'PLAN',id:card.id};
  assert.deepEqual(planTracking(old,[old]),{});
  assert.equal(planTracking({...card,optionId:null},[]),null);
  assert.ok(canRefine(reply));
  assert.equal(priorities.length,4);
  for(const [,text] of priorities) {
    const request=chatRequest(reply,'request','MESSAGE',text);
    assert.equal(request.message,text);
    assert.ok(!('priority' in request || 'optionId' in request));
  }
  assert.equal(canRefine({...reply,choices:[{...card,variantIds:[randomUUID()]}]}),false);
  assert.equal(canRefine({...reply,choices:[{action:'PRODUCT'}]}),false);
});

test('Only explicit prompts, five maximum, deduplicate, expire, skip and clear on snapshot',()=>{
  const now=Date.now();
  const prompt={...option,feedbackEligible:true,feedbackDeadline:new Date(now+1000).toISOString()};
  const pendingFeedback=[prompt,...Array.from({length:6},()=>({...prompt,recommendationId:randomUUID()}))];
  const queue=mergePrompts([],{feedbackPrompt:prompt,pendingFeedback},{},true,now);
  assert.equal(queue.length,5);
  assert.deepEqual(queue[0].reasons,[]);
  assert.equal(mergePrompts(queue,{},{},false,now+1000).length,0);
  assert.equal(mergePrompts(queue,{},{[queue[0].key]:now+1000},false,now).length,4);
  assert.equal(mergePrompts(queue,{},{},true,now).length,0);
});

test('Feedback success, duplicate, editable validation, permanent and retryable errors',()=>{
  const item={...option,reasons:['LOW_PRICE','FAMILIAR_SERVICE']};
  for(const duplicate of [true,false]) assert.ok(feedbackReceived({...item,duplicate,preferenceUpdated:!duplicate},item));
  assert.ok(!feedbackReceived({...item,duplicate:false,preferenceUpdated:false},item));
  assert.ok(feedbackFailure({status:400}).error);
  for(const status of [401,403]) assert.ok(feedbackFailure({status}).clear);
  for(const status of [404,409,410,422]) assert.ok(feedbackFailure({status}).notice);
  for(const status of [503,undefined]) assert.ok(feedbackFailure({status}).retry);
});

test('Availability uses the studio clock and accepts older offers without a preview', () => {
  const date = '2027-01-02';
  assert.equal(planAvailability(undefined), null);
  assert.equal(planAvailability({date,staffCount:1,staffName:'An'}),null);
  assert.match(planAvailability({date,staffCount:0}).title, /Chưa có giờ/);
  const preview = planAvailability({date,staffCount:1,staffName:'An',earliest:date+'T01:15:00Z'});
  assert.equal(preview.title, 'Sớm nhất 08:15 · 02/01/2027');
  assert.equal(preview.detail,'An · Chưa giữ chỗ');
});
