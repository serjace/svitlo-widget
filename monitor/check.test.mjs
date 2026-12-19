import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {readRules,windowFor,times,queues,schedule,house,inspect,retryRequest} from './check.mjs';
import {transition,send} from './notify.mjs';

const fixture = name=>JSON.parse(readFileSync(new URL('../app/src/test/resources/dec18/'+name+'.json',import.meta.url)));
const now=Date.parse('2026-12-18T10:00Z');
const r=readRules(fixture('published'));
const slots=times(fixture('time-series')),groups=queues(fixture('3'),3);
const check=days=>schedule(days,r,slots,groups);
test('shared Android queue cases',()=>{
  const a=fixture('outage-queue'),w=fixture('works');
  for(const [label,name] of fixture('queue-cases')){
    for(const row of w.data) row.reason=label;
    const run=()=>house(a,w,groups,r,windowFor(now));
    if(!name) assert.throws(run,/не розпізнано/,label);
    else assert.equal(run(),name==='3.2'?'':'довідник 3.2, адресні записи '+name,label);
  }
});

test('signed rules and Android provider key',()=>{
  assert.equal(r.version,2);
  assert.throws(()=>readRules({...fixture('published'),payload:'AAAA'}));
  assert.throws(()=>readRules(fixture('invalid')));
  const rules=readRules(fixture('rule'));
  const days=fixture('active');
  days[0].series[0].type='MAYBE_OFF';
  assert.ok(schedule(days,rules,slots,groups).count);
});
test('Kyiv calendar days include DST changes',()=>{
  const period=windowFor(now);
  assert.equal(new Date(period.from*1000).toISOString(),'2026-12-17T22:00:00.000Z');
  for(const [date,hours] of [['2026-03-29',47],['2026-10-25',49]]){
    const w=windowFor(Date.parse(date+'T11:00Z'));
    assert.equal(w.to-w.from+1,hours*3600);
  }
});
test('empty and overlapping schedules are valid, incompatible data raises an alarm',()=>{
  assert.equal(check([]).count,0);
  const days=fixture('active');
  assert.ok(check(days).overlaps>0);
  days[0].series[0].type='NEW_TYPE';
  assert.throws(()=>check(days),/NEW_TYPE/);
  days[0].series[0].time_series_id=888;
  assert.throws(()=>check(days),/невідома/);
  assert.throws(()=>times(fixture('time-series').slice(1)));
  assert.throws(()=>queues([],3));
});
test('unexpected OFF and PROBABLY_OFF overlap is detected',()=>{
  const days=fixture('active');
  const row=days[0].series[0];
  days[0].series=[{...row,type:'OFF'},{...row,type:'PROBABLY_OFF'}];
  assert.throws(()=>check(days),/накладання/);
});
test('address divergence, old events and changed reason',()=>{
  const a=fixture('outage-queue'),w=fixture('works');
  assert.match(house(a,w,groups,r,windowFor(now)),/3.2.*1.1/);
  assert.equal(house(a,w,groups,r,windowFor(now+86400000)),'');
  w.data[0].reason='other';
  assert.throws(()=>house(a,w,groups,r,windowFor(now)));
});
test('unknown state alerts once and recovery once',()=>{
  const issues={'Графік':'новий код'};
  const first=transition({},issues);
  assert.equal(first.messages.length,1);
  assert.equal(transition(first.next,issues).messages.length,0);
  assert.equal(transition(first.next,{}).messages.length,1);
  assert.equal(transition({},{}).messages.length,0);
});
test('retry only failed requests once in the same run',async()=>{
  let attempts=0, waits=0;
  const wait=async()=>{waits++};
  const transient=async()=>{if(++attempts===1)throw Error('HTTP 503');return 42};
  assert.equal(await retryRequest('api',null,transient,wait),42);
  assert.equal(attempts,2);
  assert.equal(waits,1);
  await assert.rejects(retryRequest('api',null,async()=>{throw Error('HTTP 429')},wait));
  assert.equal(waits,1);
  await assert.rejects(retryRequest('api',null,async()=>{throw new TypeError('fetch failed')},wait));
  assert.equal(waits,2);
  assert.equal(transition({},{'Графік':'HTTP 503'}).messages.length,1);
});
test('queue mismatch requires two checks, missing data cannot clear it',()=>{
  const issues={'Адреса 1':'довідник 3.2, адресні записи 1.1'};
  const first=transition({},issues);
  assert.equal(first.messages.length,0);
  assert.equal(transition(first.next,{}).messages.length,0);
  const second=transition(first.next,issues);
  assert.equal(second.messages.length,1);
  const unavailable=transition(second.next,{'Адреса 1 · довідник':'HTTP 503'});
  assert.deepEqual(unavailable.messages,['⚠️ Адреса 1 · довідник · HTTP 503']);
  assert.deepEqual(unavailable.next['Адреса 1'],second.next['Адреса 1']);
});
test('public logs never contain raw exceptions or address identifiers',async()=>{
  const result=await inspect(['1234567'],async()=>{throw Error('secret 1234567')},now);
  assert.ok(result.issues['Правила']);
  assert.doesNotMatch(JSON.stringify(result),/secret|1234567/);
});
test('Telegram rejects mismatched delivery and accepts successful response',async()=>{
  await assert.rejects(send('1:fake','123','test',async()=>({ok:false})));
  await send('1:fake','123','test',async(url,options)=>{
    assert.equal(JSON.parse(options.body).chat_id,'123');
    assert.equal(options.redirect,'error');
    return {ok:true,json:async()=>({ok:true})};
  });
});

test('December 19: comma, optional queue label and final period',()=>{
  const a=fixture('outage-queue'),w=fixture('works');
  for(const label of ['ГПВ 1,1.', 'ГПВ 1,1', 'ГПВ 1.1', 'ГПВ: підчерга № 1, 1','ГПВ черга 1.1.']){
    for(const entry of w.data) entry.reason='Графік погодинних відключень | '+label;
    assert.equal(house(a,w,groups,r,windowFor(now)),'довідник 3.2, адресні записи 1.1');
  }
  for(const label of ['ГПВ 1.1.2026','ГПВ 1,10','ГПВ 1,1 і 3,2','ГПВ 1.1 ГПВ 3.2','ГПВ 9,9','початок 1,1']){
    w.data[0].reason=label;
    assert.throws(()=>house(a,w,groups,r,windowFor(now)),undefined,label);
  }
});

test('signed labels extend existing queue formats without allowing patterns',()=>{
  const rules=readRules(fixture('labels')), w=fixture('works'), a=fixture('outage-queue');
  w.data[0].reason='ГПВ група: 1,1';
  assert.equal(house(a,w,groups,rules,windowFor(now)),'довідник 3.2, адресні записи 1.1');
  assert.throws(()=>house(a,w,groups,{...rules,queueLabels:['.*']},windowFor(now)));
});
