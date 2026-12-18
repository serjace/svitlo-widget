import {createHash} from 'node:crypto';
import {readFileSync,existsSync,writeFileSync} from 'node:fs';
import {pathToFileURL} from 'node:url';
import {inspect} from './check.mjs';

const hash = text=>createHash('sha256').update(text).digest('hex');
export function transition(prev,issues) {
  const messages=[], next={};
  for (const name of new Set([...Object.keys(prev), ...Object.keys(issues)])) {
    const old=prev[name] || {};
    const value=issues[name];
    if(!value) {
      if((name.startsWith('Адреса') && Object.keys(issues).some(k=>k.startsWith(name+' ·') || k==='ГПВ' || k==='Правила')) ||
          (name==='Графік' && (issues['ГПВ'] || issues['Півгодини'] || issues['Правила']))) {
        next[name]=old;
        continue;
      }
      if(old.sent) messages.push('✅ '+name+' · ознаку проблеми більше не виявлено');
      continue;
    }
    const info=value.startsWith('довідник ');
    const fingerprint=hash(value);
    if(old.sent===fingerprint) {next[name]={sent:fingerprint};continue}
    if(info && old.pending!==fingerprint) {
      next[name]={pending:fingerprint,...(old.sent?{sent:old.sent}:{})};
      continue;
    }
    messages.push((info?'ℹ️ ':'⚠️ ')+name+' · '+value);
    next[name]={sent:fingerprint};
  }
  return {next,messages};
}

export async function send(token,chat,text,request=fetch) {
  if(!/^\d+:[A-Za-z0-9_-]+$/.test(token) || !/^[1-9]\d+$/.test(chat)) throw Error('Telegram settings');
  const response=await request('https://api.telegram.org/bot'+token+'/sendMessage',{
    method:'POST',redirect:'error',signal:AbortSignal.timeout(15000),
    headers:{'Content-Type':'application/json'},
    body:JSON.stringify({chat_id:chat,text:text.slice(0,3900),disable_web_page_preview:true})
  });
  if(!response.ok || !(await response.json()).ok) throw Error('Telegram delivery');
}
async function main() {
  const env=process.env;
  const path='.svitlo-state/status.json';
  const ids=(env.MONITOR_HOUSE_IDS||'').trim().split(/[,\s]+/).filter(Boolean);
  if(!ids.length || ids.length>5 || ids.some(s=>!/^\d{1,10}$/.test(s))) throw Error('house configuration');
  const result=await inspect(ids);
  const prev=existsSync(path)?JSON.parse(readFileSync(path,'utf8')):{};
  const {next,messages}=transition(prev,result.issues);
  const test=env.TEST_NOTIFICATION==='true';
  const counts='Правила v'+result.version+' · відхилень '+Object.keys(result.issues).length;
  console.log(counts+' · змін для сповіщення '+messages.length);
  if(test) {
    messages.unshift('🔔 Перевірка Telegram. '+counts);
    for(const [name,value] of Object.entries(result.issues)) {
      if(!messages.some(m=>m.includes(name+' · '+value))) messages.push('🔎 '+name+' · '+value);
    }
  }
  if(messages.length) {
    const stamp=new Intl.DateTimeFormat('uk-UA',{timeZone:'Europe/Kyiv',dateStyle:'short',timeStyle:'short'}).format(new Date());
    if(messages.some(m=>m.startsWith('⚠️'))) {
      messages.push('Скопіюйте повідомлення разом із посиланням у чат проєкту «Світло» для перевірки.');
    }
    await send(env.TELEGRAM_BOT_TOKEN,env.TELEGRAM_CHAT_ID,
      ['Світло · Миколаївобленерго · '+stamp,...messages,
      'https://github.com/serjace/svitlo-widget/actions/runs/'+env.GITHUB_RUN_ID].join('\n'));
  } else if (!env.TELEGRAM_BOT_TOKEN || !env.TELEGRAM_CHAT_ID) throw Error('configuration');
  // Save only after delivery. A failed delivery will be retried on the next check.
  const data=JSON.stringify(next);
  if(data!==JSON.stringify(prev) || !existsSync(path)){
    writeFileSync(path,data);
    if(env.GITHUB_OUTPUT) writeFileSync(env.GITHUB_OUTPUT,'changed=true\n',{flag:'a'});
  }
}
if(process.argv[1] && import.meta.url===pathToFileURL(process.argv[1]).href) {
  main().catch(()=>{console.error('Перевірка не завершилась. Перевірте три секрети, доступ до Telegram та стан кешу.');process.exitCode=1});
}
