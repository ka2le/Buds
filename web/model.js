export const initial=()=>({version:1,feeds:[],episodes:[],queue:[],groups:[],current:null,preferences:{speed:1,order:'oldest',continue:true,autoDownload:false,deleteFinished:true,language:'en'},draft:'',view:'library'});
export const effective=(s,f,key)=>f?.overrides?.[key]??s.preferences[key];
export function merge(s,feed,incoming){
  const previous=new Map(s.episodes.filter(e=>e.feedId===feed.id).map(e=>[e.identity,e]));
  const seen=new Set();
  for(const item of incoming){
    if(seen.has(item.identity))continue;
    seen.add(item.identity);
    const old=previous.get(item.identity);
    // Keep references held by an in-flight playback or transfer.
    const e=old||{id:crypto.randomUUID(),feedId:feed.id,position:0,played:false,lastPlayed:0};
    Object.assign(e,item,{
      duration:item.duration??e.duration??null,
      artwork:item.artwork||e.artwork||'',
      episodeNumber:item.episodeNumber??e.episodeNumber??null,
      seasonNumber:item.seasonNumber??e.seasonNumber??null
    });
    if(!old)s.episodes.push(e);
  }
  return s;
}
export const refreshDue=(f,now=Date.now())=>now-Math.max(f.refreshedAt||0,f.refreshAttemptedAt||0)>=30*60*1000;

// A replay is committed only once playback starts or the offline file is written.
// A blocked stream or failed transfer cannot change the prior played check or date.
export function beginListening(e,now=Date.now()){
  if(e.played||e.duration&&e.position>=e.duration)e.position=0;
  e.played=false;
  e.lastPlayed=now;
}
export function sleepFinish(state,saved){
  const e=state.episodes.find(e=>e.id===state.current);
  if(!e||e.played||state.sleepStoppedAtEnd!==e.id)return null;
  return {
    id:e.id,
    next:state.preferences.continue?nextEpisode(state,e.id,saved):null,
    removes:saved.has(e.id)&&effective(state,state.feeds.find(f=>f.id===e.feedId),'deleteFinished')
  };
}

// A shared two-line prefix can hide the only distinction in adjacent titles.
// Keep a complete opening and the most useful unique words on the next line.
export function titlePreview(title,neighbor,fits){
  if(title===neighbor)return title;
  const words=title.split(/\s+/),other=neighbor.split(/\s+/);
  let i=0;
  while(i<words.length&&words[i]===other[i])i++;
  if(!i||!words[i]||!other[i])return title;
  const part=/^(part|pt\.?|del)$/i.test(words[i-1])&&/^\d+\b/.test(words[i])&&/^\d+\b/.test(other[i]);
  if(!part){
    const last=arr=>arr.at(-1).replace(/[^\p{L}\p{N}]/gu,'').toLowerCase();
    if(!/\p{L}/u.test(last(words))||!/\p{L}/u.test(last(other))||last(words)===last(other))return title;
  }
  let n=1;
  while(n<i&&fits(words.slice(0,n+1).join(' ')))n++;
  const second=words.slice(n,i).join(' ');
  if(!second||fits(second+' '+words[i])||fits(second+' '+other[i]))return title;
  const start=part?i-1:i;
  let end=words.slice(start).join(' ');
  if(!fits(end))end=part?words.slice(start,i+1).join(' '):words.at(-1);
  if(!fits(end))return title;
  while(n&& !fits(words.slice(0,n).join(' ')+'…'))n--;
  return n?words.slice(0,n).join(' ')+'…\n'+end:title;
}
export function sorted(s,feed,items){return [...items].sort((a,b)=>(a.published-b.published||a.id.localeCompare(b.id))*(effective(s,feed,'order')==='newest'?-1:1));}
export function nextEpisode(s,finished,saved){const queued=s.queue.find(id=>id!==finished&&s.episodes.some(e=>e.id===id));if(queued)return queued;const e=s.episodes.find(e=>e.id===finished);if(!e)return null;const group=s.groups.find(g=>g.includes(e.feedId))||[];for(const f of [e.feedId,...group.filter(id=>id!==e.feedId)]){const result=sorted(s,s.feeds.find(p=>p.id===f),s.episodes.filter(x=>x.feedId===f&&!x.played&&x.id!==finished&&(!saved||saved.has(x.id))))[0];if(result)return result.id;}return null;}
export function webUrl(value,base){if(typeof value!=='string'||!value.trim())return '';try{const u=new URL(value,base);return ['https:','http:'].includes(u.protocol)?u.href:'';}catch{return '';}}
export const clock=n=>{n=Math.max(0,Math.floor(n||0));return n>=3600?`${Math.floor(n/3600)}:${String(Math.floor(n/60)%60).padStart(2,'0')}:${String(n%60).padStart(2,'0')}`:`${Math.floor(n/60)}:${String(n%60).padStart(2,'0')}`;};
export function validateBackup(s){if(s?.version!==1||!Array.isArray(s.feeds)||!Array.isArray(s.episodes)||!Array.isArray(s.queue)||!Array.isArray(s.groups)||s.feeds.length>2000||s.episodes.length>100000)throw Error('This is not a Buds browser backup.');const ids=new Set();for(const f of s.feeds){if(typeof f.id!=='string'||ids.has(f.id)||!webUrl(f.url)||typeof f.title!=='string')throw Error('Invalid podcast in backup.');ids.add(f.id);f.overrides??={};}const episodes=new Set();for(const e of s.episodes){if(typeof e.id!=='string'||episodes.has(e.id)||!ids.has(e.feedId)||!webUrl(e.audio)||typeof e.title!=='string'||typeof e.description!=='string')throw Error('Invalid episode in backup.');episodes.add(e.id);e.position=Math.max(0,Number(e.position)||0);}restorePreferences(s);s.queue=s.queue.filter(id=>episodes.has(id));s.groups=s.groups.filter(Array.isArray).map(g=>g.filter(id=>ids.has(id)));s.current=episodes.has(s.current)?s.current:null;if(s.sleepStoppedAtEnd!==s.current)s.sleepStoppedAtEnd=null;return s;}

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
