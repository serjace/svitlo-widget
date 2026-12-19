import {readFileSync} from 'node:fs';
import {verify} from 'node:crypto';

const source = readFileSync(new URL('../app/src/main/java/ua/mk/svitlo/ProviderRules.java', import.meta.url),'utf8');
const key = Buffer.from(source.match(/String KEY = "([^"]+)"/)[1], 'base64');
const rulesUrl = source.match(/String SOURCE = "([^"]+)"/)[1];
const base = 'https://off.energy.mk.ua';
const known = ['ENABLE','POSSIBLE_OUTAGE','PROBABLY_OFF','OFF','SURE_OFF'];
const fallback = {endpoint:'/api/v2/schedule/active', event:'GAO', aliases:{}, version:1};
function requireValid(ok, label) { if (!ok) throw new Problem(label); }
class Problem extends Error {}
function queuePattern(rules) {
  const labels=rules.queueLabels===undefined ? [] : rules.queueLabels;
  requireValid(Array.isArray(labels) && labels.length<=12 &&
    labels.every(x=>typeof x==='string' && /^[А-Яа-яІіЇїЄєҐґA-Za-z]{2,24}$/.test(x)),'неприпустима назва черги');
  const words=['черга','підчерга',...labels].join('|');
  return new RegExp(String.raw`(?:^|[^\p{L}])(?:${words})\s*[:|–—-]?\s*№?\s*$`,'iu');
}

// Keep in sync with QueueEvidence.java and the shared queue-cases fixture.
export function parseQueue(text,valid,labels) {
  text=text.replace(/[\u00a0\u202f]/g,' ');
  const marker=/(?<!\p{L})ГПВ(?!\p{L})/iu.exec(text);
  if(!marker) return '';
  let left=0,right=text.length;
  for(const other of text.matchAll(/(?:^|[^\p{L}])(?:С?ГАВ|ГРВ)(?!\p{L})/giu)) {
    if(other.index+other[0].length<=marker.index) left=marker.index;
    else {right=other.index; break;}
  }
  const tail=(text.slice(left,marker.index)+' | '+text.slice(marker.index+3,right))
    .replace(/(?<!\d)(?:\d{1,2}:\d{2}(?::\d{2})?|\d{1,2}[./-]\d{1,2}[./-]\d{2,4}|\d{4}-\d{2}-\d{2}|\d{1,2}\.\d{2}|\d{2}\s*[-–—]\s*\d{2})(?!\d)/g,' # ');
  const context=/(?:^|[^\p{L}])(?:буд(?:инок|инку)?|вул(?:иця)?|кв(?:артира)?|ТП|ЛЕП|ПС|фідер|лінія|дата|час|о|об|від|до|із|з)\s*[.:–—-]?\s*№?\s*$/iu;
  const unit=/^\s*(?:год|хв|кВ|МВт|груд|січ|лют|берез|квіт|трав|черв|лип|серп|верес|жовт|листоп|%|:\s*\d)/iu;
  let seen='';
  for(const match of tail.matchAll(/\d+(?:\s*[.,/–—-]\s*\d+|\s+\d(?!\d))?/g)) {
    const prefix=tail.slice(0,match.index),suffix=tail.slice(match.index+match[0].length);
    if(!labels.test(prefix) && (context.test(prefix) || /\p{L}$/u.test(prefix))) continue;
    if(unit.test(suffix) || /^\p{L}/u.test(suffix)) continue;
    const token=match[0].replace(/\s+/g,' '),digits=token.replace(/[.,/ –—-]/g,'');
    if(digits.length!==2 && !/^\d{2} ?[.,] ?\d$/.test(token)) continue;
    const name=digits.slice(0,-1)+'.'+digits.at(-1);
    if(!valid.has(name) || (seen && seen!==name)) return '';
    seen=name;
  }
  return seen;
}
export function readRules({payload,signature}) {
  const bytes = Buffer.from(payload,'base64');
  requireValid(bytes.length < 16384 && verify('sha256',bytes,{key,type:'spki',format:'der'},Buffer.from(signature,'base64')), 'підпис правил недійсний');
  const r = JSON.parse(bytes);
  requireValid(r.schema===1 && Number.isInteger(r.version) && r.version>=1 &&
    /^\/api\/[a-zA-Z0-9_/-]{1,120}$/.test(r.endpoint) && !r.endpoint.includes('//') &&
    /^[A-Z_]{2,32}$/.test(r.event) && !['PLAN','AVARIYA'].includes(r.event) &&
    r.aliases && typeof r.aliases==='object' && !Array.isArray(r.aliases) &&
    Object.entries(r.aliases).every(([k,v])=>/^[A-Z0-9_]{1,48}$/.test(k) && !known.includes(k) && known.includes(v)), 'несумісні правила');
  queuePattern(r);
  return r;
}

const kyiv = new Intl.DateTimeFormat('sv-SE',{timeZone:'Europe/Kyiv',year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hourCycle:'h23'});
function local(ms) { return kyiv.format(ms); }
export function windowFor(now) {
  const date = local(now).slice(0,10);
  const midnight = Date.parse(date+'T00:00:00Z');
  function boundary(at) {
    // Convert midnight on the Kyiv calendar to UTC, including offset changes.
    let start = at;
    for(let i=0;i<2;i++) start += at-Date.parse(local(start).replace(' ','T')+':00Z');
    return start/1000;
  }
  return {date,from:boundary(midnight),to:boundary(midnight+172800000)-1};
}

export function times(rows) {
  requireValid(Array.isArray(rows) && rows.length===48,'очікується 48 півгодин');
  const ids=new Map();
  for(const row of rows) {
    requireValid(Number.isInteger(row.id) && /^(?:[01]\d|2[0-3]):(?:00|30)(?::00)?$/.test(row.start),'формат півгодини');
    ids.set(row.id,row.start.slice(0,5));
  }
  requireValid(ids.size===48 && new Set(ids.values()).size===48,'повторення півгодин');
  return ids;
}
export function queues(rows,type) {
  requireValid(Array.isArray(rows) && rows.length,'немає черг');
  const result=new Map();
  for(const q of rows) {
    requireValid(Number.isInteger(q.id) && [0,1].includes(q.enabled) && typeof q.name==='string' &&
        (type!==3 || /^\d{1,2}\.\d$/.test(q.name)) && !result.has(q.id),'формат черг');
    result.set(q.id,q.name);
  }
  return result;
}
export function schedule(days,rules,slots,groups) {
  requireValid(Array.isArray(days),'формат графіка');
  const unknown=new Set(), map=new Map();
  let overlaps=0;
  for(const day of days) {
    requireValid(Number.isFinite(Date.parse(day.from)) && (day.series===null || Array.isArray(day.series)), 'формат дня');
    const date=local(Date.parse(day.from)).slice(0,10);
    for(const row of day.series || []) {
      requireValid(slots.has(row.time_series_id) && groups.has(row.outage_queue_id),'невідома півгодина або черга');
      const id=[date,row.outage_queue_id,row.time_series_id].join('/');
      const code=Object.hasOwn(rules.aliases,row.type)?rules.aliases[row.type]:row.type;
      if (!known.includes(code)) {
        unknown.add(typeof code==='string' && /^[A-Z0-9_]{1,48}$/.test(code)?code:'невідомий формат');
        continue;
      }
      const prev=map.get(id);
      if (prev) {
        overlaps++;
        requireValid(prev===code || ['POSSIBLE_OUTAGE','ENABLE','SURE_OFF'].some(t=>prev===t || code===t),'суперечливі накладання OFF та PROBABLY_OFF');
      }
      const rank = x=>rules.riskFirst && x==='POSSIBLE_OUTAGE'?2.5:known.indexOf(x);
      if (!prev || rank(code)>rank(prev)) map.set(id,code);
    }
  }
  requireValid(!unknown.size,'нові стани '+[...unknown].sort().slice(0,6).join(', '));
  return {overlaps, count:map.size};
}
export function house(rows,works,groups,rules,period) {
  requireValid(Array.isArray(rows),'формат адресного довідника');
  const main=rows.find(x=>x.outageType?.id===3)?.outage?.name;
  const valid=new Set(groups.values());
  requireValid(valid.has(main),'немає ГПВ контрольної адреси');
  requireValid(Array.isArray(works.data),'формат адресних відключень');
  const names=new Set(), pattern=queuePattern(rules);
  for(const item of works.data) {
    requireValid(typeof item.type==='string' && item.type.length>0,'відсутній тип адресної події');
    if(![rules.event,'PLAN','AVARIYA'].includes(item.type)) {
      requireValid(!/ГПВ/iu.test(item.reason),'новий тип адресного запису ГПВ');
      continue;
    }
    const start=Date.parse(item.start_at), end=Date.parse(item.finish_at);
    requireValid(Number.isFinite(start) && Number.isFinite(end),'час адресного запису');
    if(item.type!==rules.event) {
      requireValid(Number.isFinite(Date.parse(item.updated_at)),'час оновлення робіт');
      continue;
    }
    if(local(start).slice(0,10)!==period.date || end<=start) continue;
    const name=parseQueue(String(item.reason),valid,pattern);
    requireValid(name,'не розпізнано номер черги в ГПВ');
    names.add(name);
  }
  if(names.size>1) return 'суперечливі адресні черги';
  if(names.size && !names.has(main)) return 'довідник '+main+', адресні записи '+[...names][0];
  return '';
}

async function fetchJSON(url,body) {
  const response=await fetch(url,{redirect:'error',signal:AbortSignal.timeout(16000),
    headers:{'User-Agent':'SvitloWidget/1.0 (Android)',Accept:'application/json',...(body?{'Content-Type':'application/json'}:{})},
    ...(body?{method:'POST',body:JSON.stringify(body)}:{})});
  requireValid(response.ok,'HTTP '+response.status);
  try {return await response.json()} catch {throw new Problem('очікується JSON')}
}

export async function retryRequest(url,body,get=fetchJSON,wait=()=>new Promise(resolve=>setTimeout(resolve,20000))) {
  try {return await get(url,body)} catch(error) {
    const network=error.name==='TimeoutError' || (error instanceof TypeError && error.message==='fetch failed');
    // A rate limit must not be retried immediately. Schema changes also need no second request.
    if(!network && !/^HTTP (408|5\d\d)$/.test(error.message)) throw error;
    await wait();
    return get(url,body);
  }
}

export async function inspect(houses, get=retryRequest, now=Date.now()) {
  const issues={}, period=windowFor(now);
  async function check(name,action) {
    try {return await action()} catch(e) {
      // Do not expose URLs, house IDs, provider bodies or error stacks in public logs.
      const network=(e instanceof TypeError && e.message==='fetch failed') || e.name==='TimeoutError';
      issues[name]=e instanceof Problem ? e.message : network ? 'збій мережі' : 'змінилася структура даних';
    }
  }
  const [r,slots,,,groups]=await Promise.all([
    check('Правила',async()=>readRules(await get(rulesUrl))),
    check('Півгодини',async()=>times(await get(base+'/api/schedule/time-series'))),
    ...[1,2,3].map(type=>check(['','ГАВ','СГАВ','ГПВ'][type],async()=>queues(await get(base+'/api/outage-queue/by-type/'+type),type)))
  ]);
  const rules=r||fallback;
  const stats=await check('Графік',async()=>{
    const active=await get(base+rules.endpoint);
    if(slots && groups) return schedule(active,rules,slots,groups);
  });
  for (const [index,id] of houses.entries()) {
    const label='Адреса '+(index+1);
    const [directory,works]=await Promise.all([
      check(label+' · довідник',()=>get(base+'/api/addr/dom/'+id+'/outage-queue')),
      check(label+' · відключення',()=>get('https://www.energy.mk.ua/outage/api/v1/outage',
        {page:1,perPage:50,from:period.from,to:period.to,house_id:Number(id)}))
    ]);
    if(directory!==undefined && works!==undefined && groups) {
      const note=await check(label,()=>house(directory,works,groups,rules,period));
      if(note) issues[label]=note;
    }
  }
  return {issues,stats,version:rules.version};
}
