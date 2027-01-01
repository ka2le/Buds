import test from 'node:test';
import assert from 'node:assert/strict';
import {initial,merge,mergeRefresh,changeOrder,restorePreferences,nextEpisode,effective,validateBackup,webUrl,refreshDue,titlePreview,sleepFinish,beginListening} from './model.js';
test('refresh retains progress, played state and vanished archive entries',()=>{const s=initial(),f={id:'f',overrides:{}};s.feeds=[f];s.episodes=[{id:'one',identity:'guid1',feedId:'f',title:'old',position:72,played:true,lastPlayed:10},{id:'gone',identity:'gone',feedId:'f',position:6}];merge(s,f,[{identity:'guid1',title:'updated',audio:'https://example.com/a.mp3'}]);assert.equal(s.episodes.length,2);assert.equal(s.episodes.find(e=>e.id==='one').position,72);assert.equal(s.episodes.find(e=>e.id==='one').played,true);assert.equal(s.episodes.find(e=>e.id==='one').title,'updated');assert.ok(s.episodes.find(e=>e.id==='gone'));});
test('queue wins; groups drain source before other members and never cross into unrelated feed',()=>{const s=initial();s.feeds=[{id:'a',overrides:{}},{id:'b',overrides:{}},{id:'c',overrides:{}}];s.groups=[['a','b']];s.episodes=[{id:'done',feedId:'a',played:true,published:0},{id:'same',feedId:'a',published:3},{id:'group',feedId:'b',published:1},{id:'outside',feedId:'c',published:0}];assert.equal(nextEpisode(s,'done'),'same');s.queue=['outside'];assert.equal(nextEpisode(s,'done'),'outside');s.queue=[];s.episodes.find(e=>e.id==='same').played=true;assert.equal(nextEpisode(s,'done'),'group');s.episodes.find(e=>e.id==='group').played=true;assert.equal(nextEpisode(s,'done'),null);});
test('nullable field overrides continue inheriting independently',()=>{const s=initial(),f={overrides:{speed:1.5}};s.preferences.order='newest';assert.equal(effective(s,f,'speed'),1.5);assert.equal(effective(s,f,'order'),'newest');s.preferences.speed=2;assert.equal(effective(s,f,'speed'),1.5);f.overrides.speed=null;assert.equal(effective(s,f,'speed'),2);});
test('backup validation rejects unsafe media and broken references before replacement',()=>{const s=initial();s.feeds=[{id:'a',url:'https://example.com/feed',title:'Show'}];s.episodes=[{id:'ep',feedId:'a',audio:'javascript:alert(1)',title:'bad',description:''}];assert.throws(()=>validateBackup(s));s.episodes[0].audio='https://example.com/episode.mp3';assert.equal(validateBackup(s).episodes.length,1);s.episodes[0].feedId='missing';assert.throws(()=>validateBackup(s));assert.equal(webUrl(undefined,'https://example.com/feed'),'');assert.equal(webUrl('','https://example.com/feed'),'');assert.equal(webUrl('../audio.mp3','https://example.com/show/feed'),'https://example.com/audio.mp3');});

test('keep custom and update all modify only episode order',()=>{
 const s=initial(),f={overrides:{speed:1.3,order:'newest',autoDownload:true,deleteFinished:false}};
 s.feeds=[f,{overrides:{}}];
 changeOrder(s,'newest',false);
 assert.equal(f.overrides.order,'newest');
 changeOrder(s,'oldest',false);
 assert.equal(effective(s,f,'order'),'newest');
 changeOrder(s,'oldest',true);
 assert.equal(effective(s,f,'order'),'oldest');
 assert.deepEqual(f.overrides,{speed:1.3,order:null,autoDownload:true,deleteFinished:false});
 f.overrides.deleteFinished=null;
 assert.equal(effective(s,f,'deleteFinished'),true);
});
test('existing browser libraries and backups keep their downloads',()=>{
 const s=initial();
 delete s.preferences.deleteFinished;
 assert.equal(validateBackup(structuredClone(s)).preferences.deleteFinished,false);
 restorePreferences(s);
 assert.equal(s.preferences.deleteFinished,false);
 assert.equal(initial().preferences.deleteFinished,true);
 s.preferences.deleteFinished='false';
 assert.throws(()=>validateBackup(s));
});
test('automatic downloads exclude the archive, duplicates, played episodes and disabled shows',()=>{
 const s=initial(),f={id:'a',overrides:{}};
 s.preferences.autoDownload=true;
 s.feeds=[f];
 const old={identity:'old'},fresh={identity:'fresh'};
 assert.deepEqual(mergeRefresh(s,f,[old]),[]);
 s.episodes[0].played=true;
 const added=mergeRefresh(s,f,[fresh,old]);
 assert.deepEqual(added,[s.episodes.find(e=>e.identity==='fresh').id]);
 assert.deepEqual(mergeRefresh(s,f,[fresh,old]),[]);
 f.overrides.autoDownload=false;
 assert.deepEqual(mergeRefresh(s,f,[{identity:'skipped'}]),[]);
 f.overrides.autoDownload=null;
 assert.deepEqual(mergeRefresh(s,f,[{identity:'skipped'}]),[]);
});
test('autoplay uses saved episodes in effective group order and honors explicit queue entries',()=>{
 const s=initial();
 s.feeds=[{id:'a',overrides:{}},{id:'b',overrides:{order:'newest'}}];
 s.groups=[['a','b']];
 s.episodes=[{id:'end',feedId:'a'},{id:'stream',feedId:'a'},{id:'older',feedId:'b',published:1},{id:'newer',feedId:'b',published:2}];
 const saved=new Set(['older','newer']);
 assert.equal(nextEpisode(s,'end',saved),'newer');
 saved.clear();
 assert.equal(nextEpisode(s,'end',saved),null);
 s.queue=['stream'];
 assert.equal(nextEpisode(s,'end',saved),'stream');
});

test('a refresh keeps live episode references, missing metadata and just one copy per identity',()=>{
 const s=initial(),f={id:'a',overrides:{}};
 const e={id:'1',feedId:f.id,identity:'one',position:35,played:true,artwork:'cover',episodeNumber:3,seasonNumber:2};
 s.feeds=[f];s.episodes=[e];
 merge(s,f,[{identity:'one',title:'Updated',artwork:'',episodeNumber:null},{identity:'one',title:'Duplicate'}]);
 assert.equal(s.episodes.length,1);
 assert.equal(s.episodes[0],e);
 assert.equal(e.title,'Updated');
 assert.deepEqual([e.artwork,e.episodeNumber,e.seasonNumber,e.position,e.played],['cover',3,2,35,true]);
});
test('failed attempts and successful refreshes both back off for 30 minutes',()=>{
 const f={refreshedAt:100,refreshAttemptedAt:1000};
 assert.equal(refreshDue(f,1800999),false);
 assert.equal(refreshDue(f,1801000),true);
 f.refreshedAt=2000;
 assert.equal(refreshDue(f,1801000),false);
});
test('a successful replay starts over, an unfinished episode keeps its position',()=>{
 const e={played:true,lastPlayed:10,position:30,duration:80};
 beginListening(e,20);
 assert.equal(e.played,false);
 assert.equal(e.lastPlayed,20);
 assert.equal(e.position,0);
 e.position=40;
 beginListening(e,30);
 assert.equal(e.position,40);
 e.position=80;
 beginListening(e,40);
 assert.equal(e.position,0);
});
test('only an explicit sleep stop enables finishing and respects current cleanup and queue settings',()=>{
 const s=initial(),saved=new Set(['a']);
 s.feeds=[{id:'p',overrides:{}}];
 s.episodes=[{id:'a',feedId:'p',position:60,duration:60},{id:'b',feedId:'p'}];
 s.current='a';s.queue=['b'];
 assert.equal(sleepFinish(s,saved),null);
 s.sleepStoppedAtEnd='a';
 assert.deepEqual(sleepFinish(s,saved),{id:'a',next:'b',removes:true});
 s.preferences.continue=false;
 s.feeds[0].overrides.deleteFinished=false;
 assert.deepEqual(sleepFinish(s,saved),{id:'a',next:null,removes:false});
 s.current='b';
 assert.equal(sleepFinish(s,saved),null);
 s.current='a';s.episodes[0].played=true;
 assert.equal(sleepFinish(s,saved),null);
});
test('similar titles preserve a distinct ending only when hidden by two-line clipping',()=>{
 const prefix='Travelling north on the old lighthouse path beyond the coast';
 for(const [a,b] of [['Part 1','Part 2'],['Del 2','Del 3'],['Pt. 9','Pt. 10'],['in winter','in summer']]){
   const first=prefix+' '+a,second=prefix+' '+b;
   assert.equal(titlePreview(first,second,t=>t.length<=20).split('\n')[1],a.split(' ').at(-1)==='winter'?'winter':a);
   assert.equal(titlePreview(first,second,()=>true),first);
 }
 assert.equal(titlePreview(prefix+' 2',prefix+' 3',t=>t.length<=20),prefix+' 2');
 assert.equal(titlePreview(prefix,prefix,t=>t.length<=20),prefix);
});
