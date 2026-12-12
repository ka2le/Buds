export const initial=()=>({version:1,feeds:[],episodes:[],queue:[],groups:[],current:null,preferences:{speed:1,order:'oldest',continue:true,autoDownload:false,deleteFinished:true,language:'en'},draft:'',view:'library'});
export const effective=(s,f,key)=>f?.overrides?.[key]??s.preferences[key];
export function merge(s,feed,incoming){const old=new Map(s.episodes.filter(e=>e.feedId===feed.id).map(e=>[e.identity,e]));const added=incoming.map(e=>({...old.get(e.identity),...e,id:old.get(e.identity)?.id||crypto.randomUUID(),feedId:feed.id,duration:e.duration??old.get(e.identity)?.duration??null,position:old.get(e.identity)?.position||0,played:old.get(e.identity)?.played||false,lastPlayed:old.get(e.identity)?.lastPlayed||0}));const ids=new Set(added.map(e=>e.id));s.episodes=[...s.episodes.filter(e=>!ids.has(e.id)),...added];return s;}
export function sorted(s,feed,items){return [...items].sort((a,b)=>(a.published-b.published||a.id.localeCompare(b.id))*(effective(s,feed,'order')==='newest'?-1:1));}
export function nextEpisode(s,finished,saved){const queued=s.queue.find(id=>id!==finished&&s.episodes.some(e=>e.id===id));if(queued)return queued;const e=s.episodes.find(e=>e.id===finished);if(!e)return null;const group=s.groups.find(g=>g.includes(e.feedId))||[];for(const f of [e.feedId,...group.filter(id=>id!==e.feedId)]){const result=sorted(s,s.feeds.find(p=>p.id===f),s.episodes.filter(x=>x.feedId===f&&!x.played&&x.id!==finished&&(!saved||saved.has(x.id))))[0];if(result)return result.id;}return null;}
export function webUrl(value,base){if(typeof value!=='string'||!value.trim())return '';try{const u=new URL(value,base);return ['https:','http:'].includes(u.protocol)?u.href:'';}catch{return '';}}
export const clock=n=>{n=Math.max(0,Math.floor(n||0));return n>=3600?`${Math.floor(n/3600)}:${String(Math.floor(n/60)%60).padStart(2,'0')}:${String(n%60).padStart(2,'0')}`:`${Math.floor(n/60)}:${String(n%60).padStart(2,'0')}`;};
export function validateBackup(s){if(s?.version!==1||!Array.isArray(s.feeds)||!Array.isArray(s.episodes)||!Array.isArray(s.queue)||!Array.isArray(s.groups)||s.feeds.length>2000||s.episodes.length>100000)throw Error('This is not a Buds browser backup.');const ids=new Set();for(const f of s.feeds){if(typeof f.id!=='string'||ids.has(f.id)||!webUrl(f.url)||typeof f.title!=='string')throw Error('Invalid podcast in backup.');ids.add(f.id);f.overrides??={};}const episodes=new Set();for(const e of s.episodes){if(typeof e.id!=='string'||episodes.has(e.id)||!ids.has(e.feedId)||!webUrl(e.audio)||typeof e.title!=='string'||typeof e.description!=='string')throw Error('Invalid episode in backup.');episodes.add(e.id);e.position=Math.max(0,Number(e.position)||0);}restorePreferences(s);s.queue=s.queue.filter(id=>episodes.has(id));s.groups=s.groups.filter(Array.isArray).map(g=>g.filter(id=>ids.has(id)));s.current=episodes.has(s.current)?s.current:null;return s;}

// Older browser libraries kept every file. Never silently enable deletion on upgrade.
export function restorePreferences(s){
  s.preferences={...initial().preferences,deleteFinished:false,...s.preferences};
  for(const p of [s.preferences,...s.feeds.map(f=>f.overrides)]){
    if(!p||typeof p!=='object'||Array.isArray(p))throw Error('Invalid podcast settings.');
    if(p===s.preferences||p.speed!=null){
      if(!Number.isFinite(p.speed)||p.speed<.5||p.speed>3)throw Error('Invalid playback speed.');
    }
    if((p===s.preferences||p.order!=null)&&!['oldest','newest'].includes(p.order))throw Error('Invalid episode order.');
    for(const key of ['autoDownload','deleteFinished','continue']){
      if((p===s.preferences||p[key]!=null)&&typeof p[key]!=='boolean')throw Error('Invalid playback setting.');
    }
  }
  if(!['en','sv'].includes(s.preferences.language))s.preferences.language='en';
}
export function changeOrder(s,order,updateAll){
  s.preferences.order=order;
  if(updateAll)for(const f of s.feeds)f.overrides.order=null;
}
export function mergeRefresh(s,feed,incoming){
  const before=new Set(s.episodes.filter(e=>e.feedId===feed.id).map(e=>e.identity));
  merge(s,feed,incoming);
  if(!before.size||!effective(s,feed,'autoDownload'))return [];
  return s.episodes.filter(e=>e.feedId===feed.id&&!before.has(e.identity)&&!e.played).map(e=>e.id);
}
