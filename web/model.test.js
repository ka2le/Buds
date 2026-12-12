import test from 'node:test';
import assert from 'node:assert/strict';
import {initial,merge,mergeRefresh,changeOrder,restorePreferences,nextEpisode,effective,validateBackup,webUrl} from './model.js';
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
