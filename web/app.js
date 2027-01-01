import {initial,effective,merge,sorted,nextEpisode,webUrl,clock,validateBackup,restorePreferences,mergeRefresh,changeOrder,refreshDue,titlePreview,sleepFinish,beginListening} from './model.js';
import {fetchFeed,parseFeed} from './feed.js';
import * as db from './store.js';
const $=s=>document.querySelector(s), audio=$('#audio');
let state=await db.get('library','state')||initial(), offline=new Set(await db.keys('audio'));
restorePreferences(state);
let view=state.view||'library',feedId=state.feedId||null,limit=60,expanded=false,editing=false,joining=null,playerError='',objectUrl='',loading=false,refreshing=new Set(),downloads=new Map(),sleep=0,sleepEnd=false,timerStoppedEpisode=null,returnPoint=null,lastTick=null,writeTimer,noticeTimer;
let loadGeneration=0, settingsTarget=null, groupMode=false, pendingStart=false;
const settingsScrolls=new Map();let containingSettingsScroll=0;
const selections=new Map(Object.entries(state.selections||{}).map(([id,ids])=>[id,new Set(ids)]));
const selection=()=>selections.get(feedId)||new Set();
const visibleEpisodes=f=>sorted(state,f,state.episodes.filter(e=>e.feedId===f.id&&(!f.hidePlayed||!e.played||offline.has(e.id)||
  selection().has(e.id)||downloads.has(e.id)||e.retryDownload&&e.downloadError||
  e.id===state.current&&(pendingStart||playerError))));
let undoAction=null;
const beanPath='M-98,6 C-100,-42 -56,-66 0,-64 C58,-62 100,-40 98,4 C96,44 66,64 36,60 C18,58 10,44 0,44 C-10,44 -18,58 -36,60 C-66,64 -96,46 -98,6 Z';
const beans=(cls='')=>`<svg class="beans ${cls}" viewBox="${cls?'0 0 512 512':'31 88 450 336'}" aria-hidden="true"><path d="${beanPath}" transform="translate(116 214) rotate(-80) scale(1.24)"/><path d="${beanPath}" transform="translate(396 298) rotate(80) scale(1.24)"/>${cls?`<g fill="none" stroke="currentColor" stroke-width="14" stroke-linecap="round"><path d="M211 203a30 30 0 0 1 0 33M232 188a56 56 0 0 1 0 63M301 299a30 30 0 0 0 0 33M280 284a56 56 0 0 0 0 63"/></g>`:''}</svg>`;
const glyph=(name)=>{if(name==='eye'||name==='eye-off')return `<svg viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M2 12Q12 2.2 22 12Q12 21.8 2 12Z"/><path fill="currentColor" stroke="none" d="${beanPath}" transform="translate(12 12.3) rotate(-18) scale(.03878)"/>${name==='eye-off'?'<path d="M4 21 20 3" stroke-width="2.1"/>':''}</svg>`;if(name==='settings')return `<svg viewBox="0 0 24 24" aria-hidden="true" fill="currentColor"><path d="M5.5 3v18M12 3v18M18.5 3v18" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/>${[[5.5,15],[12,7.5],[18.5,12.5]].map(([x,y])=>`<path d="${beanPath}" transform="translate(${x} ${y}) scale(.037755)"/>`).join('')}</svg>`;if(name==='more')return `<svg viewBox="0 0 24 24" aria-hidden="true" fill="currentColor">${[4.6,12,19.4].map((x,i)=>`<path d="${beanPath}" transform="translate(${x} 12) rotate(${i===1?25:-25}) scale(.02551)"/>`).join('')}</svg>`;const paths={sleep:'M17 3C4-1-1 17 10 21C16 23 21 19 22 14C13 18 8 7 17 3Z',warning:'M12 3 2 21H22Z M12 9v5m0 3v.2',refresh:'M20 10a8 8 0 1 0-1.6 7M20 4v6h-6',playback:'M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0 M10 8.5v7l5.5-3.5Z',groups:'M6 3H21V18H6Z M2 7V22H17 M14 13V7H18 M14 13a2 2 0 1 1-4 0 2 2 0 1 1 4 0',forward:'M9 6l6 6-6 6',list:'M4 8h1m3 0h12M4 12h1m3 0h12M4 16h1m3 0h12',rss:'M4 4a16 16 0 0 1 16 16 M4 10a10 10 0 0 1 10 10 M6 18a1 1 0 1 1-2 0 1 1 0 1 1 2 0',settings:'M9 3h6l1 3 3 1 2 5-2 5-3 1-1 3H9l-1-3-3-1-2-5 2-5 3-1Z M15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0',back:'M19.5 12H5m6-6-6 6 6 6',close:'M6 6l12 12M18 6 6 18',add:'M12 4v16M4 12h16',collapse:'m5 9 7 7 7-7',eye:'M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12Zm13 0a3 3 0 1 1-6 0 3 3 0 0 1 6 0',download:'M12 3v11.5m-5-5 5 5 5-5M3.5 15.5q8.5 9 17 0',full:'M8 3H3v5m13-5h5v5M3 16v5h5m8 0h5v-5'};return `<svg viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="${paths[name]||paths.settings}"/></svg>`;};

// Only application-owned strings pass through this table.
const swedish={
 "This is a webpage. Paste the podcast’s RSS or Atom link.":"Det här är en webbsida. Klistra in poddens RSS- eller Atom-länk.",
 "Couldn’t refresh this podcast":"Det gick inte att uppdatera podden",
 "Couldn’t download this episode":"Det gick inte att hämta avsnittet",
 "Couldn’t play this episode":"Det gick inte att spela upp avsnittet",
 "Buds couldn’t read this download. Retry uses the saved copy.":"Buds kunde inte läsa hämtningen. Vid ett nytt försök används den sparade kopian.",
 "Download timed out.":"Hämtningen tog för lång tid.",
 "Browser storage is full. Delete another download and retry.":"Webbläsarens lagring är full. Ta bort en annan hämtning och försök igen.",
 "Details":"Detaljer",
 "Finish and delete download":"Avsluta och ta bort hämtningen",
 "End":"Slut",
 "Sleep timer ended. Play starts over.":"Insomningstimern har gått ut. Spela upp från början.",
 "Finishing deletes this download.":"Om du avslutar tas hämtningen bort.",
 "Finish and continue":"Avsluta och fortsätt",
 "Finish episode":"Avsluta avsnittet",
 "Audio output":"Ljudutgång",
 "System default":"Systemets standard",
 "Choose audio output":"Välj ljudutgång",
 "Audio output disconnected. Reconnect it or choose another output.":"Ljudutgången kopplades från. Anslut den igen eller välj en annan ljudutgång.",
 "Couldn’t switch audio output":"Det gick inte att byta ljudutgång",
 "Played":"Spelat",
 "Refresh podcast":"Uppdatera podden",
 "Refresh podcasts":"Uppdatera poddar",
 "Refreshing":"Uppdaterar",
 "Playback": "Uppspelning",
 "Playback groups": "Uppspelningsgrupper",
 "Playback speed": "Uppspelningshastighet",
 "Newest first": "Nyast först",
 "Autoplay next": "Spela nästa automatiskt",
 "Downloads": "Hämtningar",
 "Download new episodes": "Hämta nya avsnitt",
 "Delete after playback": "Ta bort efter uppspelning",
 "All podcasts": "Alla poddar",
 "On": "På",
 "Off": "Av",
 "Settings": "Inställningar",
 "Close settings": "Stäng inställningar",
 "Back to settings": "Tillbaka till inställningar",
 "Return from settings": "Stäng inställningar",
 "Use default": "Använd standard",
 "Use default for": "Använd standardvärdet för",
 "Use default playback speed": "Använd standardhastighet",
 "Episodes": "Avsnitt",
 "Subscription": "Prenumeration",
 "App language": "Appspråk",
 "Mark all played": "Markera alla som spelade",
 "Mark all unplayed": "Markera alla som ospelade",
 "Copy feed URL": "Kopiera flödesadress",
 "Copied": "Kopierad",
 "Select the address to copy": "Markera adressen för att kopiera",
 "Feed URL": "Flödesadress",
 "Unsubscribe": "Avsluta prenumeration",
 "Update custom orders too?": "Även uppdatera egna sorteringar?",
 "The new default will be newest first.": "Ny standard blir nyast först.",
 "The new default will be oldest first.": "Ny standard blir äldst först.",
 "Update all": "Uppdatera alla",
 "Keep custom": "Behåll egna",
 "Cancel": "Avbryt",
 "Add": "Lägg till",
 "Added": "Tillagd",
 "Updated": "Uppdaterad",
 "Add podcast": "Lägg till podd",
 "Close add podcast": "Stäng Lägg till podd",
 "RSS feed URL": "Adress till RSS-flöde",
 "Feed blocked by its host?": "Blockerar värden flödet?",
 "Retry, use another official HTTPS feed URL, or import the feed XML from its host. Saved episodes stay available.": "Försök igen, använd en annan officiell HTTPS-adress eller importera flödets XML-fil. Sparade avsnitt finns kvar.",
 "Import RSS / Atom XML": "Importera RSS- eller Atom-fil",
 "Back to library": "Tillbaka till biblioteket",
 "Add a podcast by its RSS feed URL.": "Lägg till en podd med adressen till dess RSS-flöde.",
 "Downloaded": "Hämtade",
 "Download": "Hämta",
 "Delete download": "Ta bort hämtning",
 "Delete all selected": "Ta bort alla markerade",
 "Cancel download": "Avbryt hämtning",
 "Retry": "Försök igen",
 "Retry download": "Försök hämta igen",
 "Retry playback": "Försök spela igen",
 "Retry feed": "Försök uppdatera igen",
 "Import XML": "Importera XML",
 "Import feed XML": "Importera flödets XML-fil",
 "Show more episodes": "Visa fler avsnitt",
 "Show more history": "Visa mer historik",
 "Show more": "Visa fler",
 "Show played episodes": "Visa spelade avsnitt",
 "Hide played episodes": "Dölj spelade avsnitt",
 "No unplayed episodes. The eye shows played ones.": "Inga ospelade avsnitt. Ögat visar spelade avsnitt.",
 "Episode options": "Avsnittsalternativ",
 "No episode notes.": "Ingen avsnittsbeskrivning.",
 "Select": "Markera",
 "Select all above": "Markera alla ovanför",
 "Select all below": "Markera alla nedanför",
 "Select episode": "Markera avsnitt",
 "Select all episodes": "Markera alla avsnitt",
 "Deselect episode": "Avmarkera avsnitt",
 "Deselect all episodes": "Avmarkera alla avsnitt",
 "Selected episode actions": "Åtgärder för markerade avsnitt",
 "Clear selection": "Avmarkera",
 "Order": "Ordna",
 "Mark as played": "Markera som spelade",
 "Mark as unplayed": "Markera som ospelade",
 "Mark played": "Markera som spelat",
 "Mark played?": "Markera som spelat?",
 "Mark unplayed": "Markera som ospelat",
 "Marked played": "Markerat som spelat",
 "Marked unplayed": "Markerat som ospelat",
 "Undo": "Ångra",
 "Stream now": "Strömma nu",
 "Browser queue": "Webbläsarkö",
 "Queue": "Kö",
 "Remove from queue": "Ta bort från kön",
 "Add to queue": "Lägg till i kön",
 "Move earlier in queue": "Flytta upp i kön",
 "Move later in queue": "Flytta ned i kön",
 "Open audio at host ↗": "Öppna ljudfilen hos värden ↗",
 "Episodes play in this order, before playback groups.": "Avsnitten spelas i den här ordningen före uppspelningsgrupper.",
 "Add episodes from their ••• actions. Your current episode keeps playing while you browse.": "Lägg till avsnitt från menyn •••. Det aktuella avsnittet fortsätter spela medan du bläddrar.",
 "Listening history": "Lyssningshistorik",
 "Episodes you listen to or mark played appear here.": "Här visas avsnitt som du lyssnar på eller markerar som spelade.",
 "Move earlier": "Flytta upp",
 "Move later": "Flytta ned",
 "Group with another podcast": "Gruppera med en annan podd",
 "Group with": "Gruppera med",
 "Remove from group": "Ta bort från grupp",
 "Cancel grouping": "Avbryt gruppering",
 "How to group": "Så grupperar du",
 "Hold and drag onto a podcast to group. Drop near its top or bottom to set priority, or into a gap to separate. After the current podcast finishes, the group plays from the top.": "Håll och dra till en podd för att gruppera. Släpp nära över- eller underkanten för att ändra prioritet, eller i ett mellanrum för att dela upp. Efter den aktuella podden spelas gruppen uppifrån.",
 "Subscribed podcasts will appear here.": "Dina prenumerationer visas här.",
 "Play": "Spela",
 "Pause": "Pausa",
 "Expand player": "Öppna spelaren",
 "Collapse player": "Fäll ihop spelaren",
 "Full player": "Spelare",
 "Now playing": "Spelas nu",
 "Change playback speed": "Ändra uppspelningshastighet",
 "Slower": "Långsammare",
 "Faster": "Snabbare",
 "Speed for": "Hastighet för",
 "Back": "Bakåt",
 "Forward": "Framåt",
 "Episode position": "Position i avsnittet",
 "Return to": "Tillbaka till",
 "Dismiss return point": "Ta bort återgångspunkten",
 "Sleep timer": "Insomningstimer",
 "Add 5 minutes": "Lägg till 5 minuter",
 "Turn sleep timer off": "Stäng av insomningstimern",
 "End of episode": "Avsnittets slut",
 "Sleep timer finished. Your position is saved.": "Insomningstimern har gått ut. Din position är sparad.",
 "Sleep timer finished at the end of the episode.": "Insomningstimern stoppade uppspelningen vid avsnittets slut.",
 "Podcast settings": "Poddinställningar",
 "Episode settings": "Avsnittsinställningar",
 "General settings": "Allmänna inställningar",
 "Fullscreen": "Helskärm",
 "Exit fullscreen": "Avsluta helskärm",
 "Browser library": "Webbläsarbibliotek",
 "Browser help": "Webbläsarhjälp",
 "Saved in this browser. Backups exclude audio files.": "Sparas i den här webbläsaren. Säkerhetskopior innehåller inte ljudfiler.",
 "Export backup": "Exportera säkerhetskopia",
 "Import backup / OPML": "Importera säkerhetskopia / OPML",
 "Press Escape or choose Exit fullscreen to leave fullscreen.": "Tryck på Escape eller välj Avsluta helskärm för att lämna helskärmsläget.",
 "Feeds and downloads require host permission. New episodes download on refresh while Buds is open. Browser storage can be cleared. Export a backup before moving browsers or clearing site data.": "Flöden och hämtningar kräver värdens tillstånd. Nya avsnitt hämtas vid uppdatering medan Buds är öppet. Webbläsarens lagring kan rensas. Exportera en säkerhetskopia innan du byter webbläsare eller rensar webbplatsdata.",
 "Audio could not play. Retry or open the audio at its host.": "Ljudet kunde inte spelas. Försök igen eller öppna ljudfilen hos värden.",
 "Audio host could not be reached or this format is unsupported. Retry playback, or open the audio at its host from episode notes.": "Ljudvärden kunde inte nås eller formatet stöds inte. Försök igen eller öppna ljudfilen hos värden via avsnittsmenyn.",
 "Press Play to continue. Your browser blocked automatic playback.": "Tryck på Spela för att fortsätta. Webbläsaren blockerade automatisk uppspelning.",
 "Audio exceeds the 250 MB offline limit.": "Ljudfilen är större än 250 MB.",
 "Audio host did not allow saving.": "Ljudvärden tillät inte hämtningen.",
 "Audio saved in this browser.": "Ljudet har sparats i webbläsaren.",
 "Offline save cancelled.": "Hämtningen avbröts.",
 "Cannot save this episode offline": "Det gick inte att hämta avsnittet",
 "Could not delete download": "Det gick inte att ta bort hämtningen",
 "Streaming may still work. Check host access and browser storage.": "Det kan fortfarande gå att strömma. Kontrollera åtkomst och webbläsarens lagring.",
 "The audio file is empty.": "Ljudfilen är tom.",
 "The host returned a page instead of audio.": "Värden returnerade en webbsida i stället för ljud.",
 "Feed file exceeds 32 MB.": "Flödesfilen är större än 32 MB.",
 "Feed request timed out. Retry when connected.": "Tidsgränsen för flödet överskreds. Försök igen när du är ansluten.",
 "Browser request blocked or host unreachable. Retry, use an official HTTPS feed, or import XML.": "Begäran blockerades eller värden kunde inte nås. Försök igen, använd ett officiellt HTTPS-flöde eller importera XML.",
 "Enter a valid HTTPS RSS or Atom feed URL first.": "Ange en giltig HTTPS-adress till ett RSS- eller Atomflöde först.",
 "Invalid XML. Choose an RSS or Atom feed.": "Ogiltig XML. Välj ett RSS- eller Atomflöde.",
 "This URL is not an RSS or Atom feed.": "Adressen leder inte till ett RSS- eller Atomflöde.",
 "No playable audio enclosures found in this feed.": "Flödet innehåller inga spelbara ljudfiler.",
 "This HTTPS page cannot load an HTTP feed. Try its official HTTPS URL or import its XML.": "Denna HTTPS-sida kan inte läsa HTTP-flöden. Använd flödets officiella HTTPS-adress eller importera XML.",
 "Feed exceeds the 32 MB browser limit. Import a smaller feed XML.": "Flödet överskrider gränsen på 32 MB. Importera en mindre XML-fil.",
 "Import cancelled.": "Importen avbröts.",
 "Library restored. Offline audio is not part of backups.": "Biblioteket har återställts. Hämtade ljudfiler ingår inte i säkerhetskopior.",
 "Import exceeds 50 MB.": "Importen är större än 50 MB.",
 "Importing subscriptions…": "Importerar prenumerationer…",
 "Choose a Buds JSON backup or OPML subscription list.": "Välj en säkerhetskopia från Buds i JSON-format eller en prenumerationslista i OPML-format.",
 "No feed URLs found in OPML.": "Inga flödesadresser hittades i OPML-filen.",
 "Fullscreen is not supported in this browser. Use its own fullscreen or Add to Home Screen option if available.": "Webbläsaren saknar stöd för helskärm. Prova webbläsarens egen funktion eller Lägg till på hemskärmen.",
 "Today": "I dag"
};
const sv=()=>state.preferences.language==='sv';
const ui=text=>sv()&&Object.hasOwn(swedish,text)?swedish[text]:text;
const speedLabel=value=>String(value).replace('.',sv()?',':'.')+'×';
function applyLanguage(){
 document.documentElement.lang=sv()?'sv':'en';
 for(const el of document.querySelectorAll('[data-ui]')){
  el.dataset.ui||=el.textContent;
  el.textContent=ui(el.dataset.ui);
 }
 for(const [id,title] of Object.entries({settings:'Settings',settingsClose:'Close settings',settingsBackdrop:'Return from settings',settingsBack:'Back to settings',expandedPlayer:'Full player',feedUrl:'RSS feed URL'})){
  document.getElementById(id).setAttribute('aria-label',ui(title));
 }
 $('#settingsBack').innerHTML=glyph('back');
 $('#feedUrl').placeholder=ui('RSS feed URL');
 $('#subscribe').textContent=ui('Add');
 updateFullscreen();
}
const tool=(action,label,mark,extra='')=>`<button class="tool" data-action="${action}" aria-label="${escape(ui(label))}" title="${escape(ui(label))}" ${extra}>${glyph(mark)}</button>`;
function speedControl(value,id){return `<div class="speedControl" data-speed-target="${id}"><div>${button('slower','Slower','−',value<=.5?'disabled':'')}<output>${speedLabel(Number(value))}</output>${button('faster','Faster','+',value>=3?'disabled':'')}</div><div class="speedRange" style="--progress:${(value-.5)/2.5*100}%">${Array.from({length:11},(_,i)=>`<span class="speedTick ${.5+i*.25<=value?'passed':''} ${[2,6,10].includes(i)?'major':''}" style="left:${i*10}%"></span>`).join('')}<input id="${id}" aria-label="${ui('Playback speed')}"  aria-valuetext="${speedLabel(value)}" type="range" min="0.5" max="3" step="0.05" value="${value}"></div></div>`;}
function playSymbol(playing){return `<svg class="playSymbol" viewBox="0 0 100 100" aria-hidden="true">${playing?'<rect x="35.5" y="32" width="10" height="36" rx="3"/><rect x="54.5" y="32" width="10" height="36" rx="3"/>':'<path d="M40 31 71 50 40 69Z" stroke="currentColor" stroke-width="4.5" stroke-linejoin="round"/>'}</svg>`;}
function episodeStarted(e){return !e.played&&(e.position||0)>1&&(e.duration||0)>0;}
function episodeMeta(e){const current=e.id===state.current,started=episodeStarted(e),date=started?'':age(e.published),length=duration(e);return `${current&&!e.played?`<svg class="soundWaves ${audio.paused?'':'playing'}" viewBox="0 0 16 16" aria-label="${ui('Now playing')}" ><g fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round"><path d="M5.72 4.65A5 5 0 0 1 5.72 11.35"/><path d="M9.43 1.31A10 10 0 0 1 9.43 14.69"/></g><circle cx="2.4" cy="8" r="1.6" fill="currentColor"/></svg>`:e.played?`<span class="episodeAge" aria-label="${ui('Played')}">✓</span>`:''}${date?`<span class="episodeAge">${date}${length?' · ':''}</span>`:''}${length?`<span>${length}</span>`:''}`;}

function skipButton(seconds){const forward=seconds>0,n=Math.abs(seconds);return `<button class="skip ${n===60?'longSkip':''}" data-action="skip" data-seconds="${seconds}" aria-label="${ui(forward?'Forward':'Back')} ${n} ${sv()?'sekunder':'seconds'}"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 4A8 8 0 1 1 4.58 9M12.6 1.2 9.4 4l3.2 2.8" transform="${forward?'translate(24 0) scale(-1 1)':''}" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"/><text x="12" y="14.6" text-anchor="middle">${n}</text></svg></button>`;}


const scrolls=new Map(),loadedCounts=new Map();let viewKey=view+(feedId||'');
const escape=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const find=id=>state.episodes.find(e=>e.id===id), podcast=id=>state.feeds.find(f=>f.id===id);
const selected=()=>find(state.current), currentFeed=()=>podcast(selected()?.feedId);
const button=(action,label,text=label,extra='')=>`<button data-action="${action}" ${extra} aria-label="${escape(ui(label))}">${escape(ui(text))}</button>`;
function art(url,title,cls=''){url=webUrl(url);return `<span class="art ${cls}"><span>${escape(title)}</span>${url?`<img src="${escape(url)}" alt="" loading="lazy" referrerpolicy="no-referrer">`:''}</span>`;}
document.addEventListener('error',e=>{if(e.target instanceof HTMLImageElement)e.target.hidden=true;},true);
function notice(message,undo){$('#notice').dataset.transient=String([ui('Audio saved in this browser.'),ui('Added'),ui('Updated')].some(s=>message.startsWith(s)));undoAction=undo||null;$('#notice').replaceChildren(document.createTextNode(ui(message)));if(undo){const b=document.createElement('button');b.textContent=ui('Undo');b.onclick=()=>{const action=undoAction;undoAction=null;action?.();$('#notice').replaceChildren();};$('#notice').append(b);}clearTimeout(noticeTimer);noticeTimer=setTimeout(()=>{$('#notice').replaceChildren();undoAction=null;},7000);}
function persist(){state.selections=Object.fromEntries([...selections].map(([id,ids])=>[id,[...ids]]));clearTimeout(writeTimer);writeTimer=null;return db.put('library','state',state).catch(e=>{notice('Library could not be saved. Export a backup now. '+e.message);throw e;});}
function scheduleSave(){state.selections=Object.fromEntries([...selections].map(([id,ids])=>[id,[...ids]]));if(writeTimer)return;writeTimer=setTimeout(()=>persist().catch(()=>{}),1000);}
function age(n){if(!n)return '';const d=Math.max(0,Math.floor((Date.now()-n)/86400000));return d===0?ui('Today'):d<7?d+'d':d<30?Math.floor(d/7)+(sv()?'v':'w'):d<365?Math.floor(d/30)+(sv()?'mån':'mo'):Math.floor(d/365)+(sv()?'år':'y');}
function duration(e){const n=(e.id===state.current&&Number.isFinite(audio.duration)?audio.duration:e.duration)||0;if(!n)return '';const started=episodeStarted(e),minutes=Math.ceil(Math.max(0,n-(started?e.position||0:0))/60);return (minutes>=60?Math.floor(minutes/60)+(sv()?' tim ':' h ')+String(minutes%60).padStart(2,'0'):minutes+' min')+(started?(sv()?' kvar':' left'):'');}
function coverLink(e,f,url){
 const label=(sv()?'Öppna ':'Open ')+f.title;
 return `<button class="coverLink" data-action="episode-feed" data-id="${escape(e.id)}" aria-label="${escape(label)}">${art(url,f.title)}</button>`;
}
const percentage=(position,total)=>Math.min(100,(position||0)/(total||Infinity)*100);
function libraryError(error,action,label,extra=''){
 const message=error.message||error,details=error.details;
 const status=details?.match?.(/\bHTTP [1-5]\d\d\b/)?.[0];
 return `<div class="error libraryError">
  <span role="status">${escape(ui(message))}${status?' ('+status+')':''}</span>
  ${details&&details!==message&&details!==status?`<details class="diagnostics"><summary>${ui('Details')}</summary><p>${escape(details)}</p></details>`:''}
  ${button(action,label,action==='retry-play'?label:'Retry')}${extra}
 </div>`;
}
function row(e,mixed=false,queueIndex=-1){
 const f=podcast(e.feedId), sharedArt=!mixed&&(!e.artwork||e.artwork===f?.artwork),current=e.id===state.current, playing=current&&!audio.paused, saved=offline.has(e.id), downloading=downloads.get(e.id),selecting=view==='feed'&&selection().size>0,checked=selection().has(e.id);
 const actionTitle=escape(e.title+(mixed?' · '+f.title:''));
 const cancel=downloading&&!current;
 return `<article class="episode ${sharedArt?'sharedArt':''} ${current?'current':''} ${checked?'selected':''} ${e.played?'played':''}" data-id="${escape(e.id)}" data-show="${escape(e.feedId)}">${selecting?`<input class="episodeSelect" type="checkbox" data-action="select" aria-label="${ui('Select')} ${escape(e.title)}" ${checked?'checked':''}>`:coverLink(e,f,e.artwork||f?.artwork)}<details class="notes"><summary ${selecting?'data-action="select"':''}><strong data-title="${escape(e.title)}">${escape(e.title)}</strong>${mixed?`<span class="showName">${escape(f?.title)}</span>`:''}<span class="preview">${escape(e.description.slice(0,180))}</span></summary><div class="description">${escape(e.description)||ui('No episode notes.')}</div><p class="time">${e.published?escape(new Date(e.published).toLocaleString(sv()?'sv-SE':'en')):''}</p></details><div class="episodeSide"><div class="meta">${episodeMeta(e)}</div><div class="episodeControls"><button class="play ${!saved&&!current?'download':''}" data-action="${cancel?'cancel-download':saved||current?'play':'download'}" aria-label="${ui(cancel?'Cancel download':saved||current?playing?'Pause':'Play':'Download')} ${actionTitle}">${cancel?'×':saved||current?playSymbol(playing):glyph('download')}</button><details class="episodeMenu"><summary aria-label="${ui('Episode options')} ${actionTitle}">${glyph('more')}</summary><div class="actions">${view==='feed'?button('select',checked?'Deselect episode':'Select episode')+button('select-above','Select all above')+button('select-below','Select all below')+'<span class="menuRule" aria-hidden="true"></span>':''}${!saved&&!current?button('play','Stream now'):!saved&&!downloading?button('download','Download'):current&&downloading?button('cancel-download','Cancel download'):''}${button('mark',e.played?'Mark unplayed':'Mark played')}${saved?button('delete-audio','Delete download'):''}<details class="browserActions"><summary>${ui('Browser queue')}</summary>${button('queue',state.queue.includes(e.id)?'Remove from queue':'Add to queue')}${queueIndex>=0?button('queue-up','Move earlier in queue')+button('queue-down','Move later in queue'):''}<a href="${escape(webUrl(e.audio))}" target="_blank" rel="noopener noreferrer">${ui('Open audio at host ↗')}</a></details></div></details></div></div>${!e.played?`<div class="rowProgress" style="--heard:${percentage(e.position,e.duration)}%" ${episodeStarted(e)?'':'hidden'}></div>`:''}
 ${e.downloadError?libraryError(e.downloadError,'download','Retry download'):''}
 ${current&&playerError?libraryError(playerError,'retry-play','Retry playback'):''}</article>`;
}
// Measure against the real title column after feed, layout or font changes.
const measure=document.createElement('canvas').getContext('2d');
function fitTitles(){
 const titles=[...document.querySelectorAll('main section:not([hidden]) .notes strong')];
 if(!titles.length||!measure)return;
 const style=getComputedStyle(titles[0]);
 measure.font=style.fontWeight+' '+style.fontSize+' '+style.fontFamily;
 const spacing=parseFloat(style.letterSpacing)||0;
 const widths=titles.map(node=>node.clientWidth);
 titles.forEach((node,i)=>{
   const title=node.dataset.title;
   let text=title;
   if(widths[i]&&!node.closest('details').open){
     const feed=node.closest('article').dataset.show;
     for(const j of [i-1,i+1]){
       if(!widths[j]||feed!==titles[j].closest('article').dataset.show)continue;
       const width=Math.max(widths[i],widths[j]);
       text=titlePreview(title,titles[j].dataset.title,t=>measure.measureText(t).width+spacing*t.length<=width);
       if(text!==title)break;
     }
   }
   if(node.textContent!==text)node.textContent=text;
   if(text===title)node.removeAttribute('aria-label');
   else node.setAttribute('aria-label',title);
 });
}
let titlesFrame;
function scheduleTitles(){cancelAnimationFrame(titlesFrame);titlesFrame=requestAnimationFrame(fitTitles);}
document.fonts.ready.then(scheduleTitles);
window.addEventListener('resize',scheduleTitles);
document.addEventListener('toggle',event=>{if(event.target.matches('.notes,.offlineList'))scheduleTitles();},true);
function replaceContent(root,html){
  if(root.closest('main'))scheduleTitles();
  const detailKey=node=>{
    if((root.id==='expandedPlayer'&&(node.className||node.id))||node.classList.contains('offlineList'))return node.className||node.id;
    const row=node.closest('[data-id]');return row?row.dataset.id+':'+node.className:'root:'+Array.from(root.querySelectorAll('details')).indexOf(node);};
  const open=new Set(Array.from(root.querySelectorAll('details[open]'),detailKey));
  const active=document.activeElement, owns=root.contains(active), activeId=owns?active.id:'', action=owns?active.dataset.action:'', item=owns?active.closest('[data-id]')?.dataset.id:null, tile=owns?active.closest('[data-feed]')?.dataset.feed:null;
  const detail=owns?active.closest('details'):null, summary=active?.tagName==='SUMMARY', activeDetail=detail?detailKey(detail):null;
  const scroll=root.scrollTop, page=window.scrollY,nestedScrolls=Array.from(root.querySelectorAll('.playerContent,.playerNotes'),node=>node.scrollTop);
  root.innerHTML=html;
  for(const node of root.querySelectorAll('details'))if(open.has(detailKey(node)))node.open=true;
  if(owns){const scope=item?root.querySelector('[data-id="'+CSS.escape(item)+'"]'):tile?root.querySelector('[data-feed="'+CSS.escape(tile)+'"]'):root;
    const next=activeId?root.querySelector('#'+CSS.escape(activeId)):action?scope?.querySelector('[data-action="'+CSS.escape(action)+'"]'):summary?Array.from(root.querySelectorAll('details')).find(d=>detailKey(d)===activeDetail)?.querySelector('summary'):null;
    const target=next&&!next.disabled?next:scope?.querySelector('.episodeMenu summary')||root.querySelector('.episodeMenu summary');target?.focus({preventScroll:true});
  }
  root.scrollTop=scroll;Array.from(root.querySelectorAll('.playerContent,.playerNotes')).forEach((node,i)=>node.scrollTop=nestedScrolls[i]||0);window.scrollTo(0,page);
}
// Preserve each caller across browser Back. Coalesce renders so switching from
// the full player to its feed does not leave a second player in history.
let routePending=false,rewinding=false;
const routeStack=()=>[
 ...(view==='library'?[]:[view]),
 ...(expanded?['player']:[]),
 ...($('#settings').hidden?[]:['settings']),
 ...(groupMode?['groups']:[]),
 ...(joining?['joining']:[]),
 ...($('#orderDialog').open?['order']:[])
];
function requestRouteSync(){
 if(routePending||rewinding)return;
 routePending=true;
 queueMicrotask(()=>{
  routePending=false;
  if(rewinding)return;
  const stack=routeStack(),depth=history.state?.budsDepth||0;
  if(depth>stack.length){
   rewinding=true;
   history.go(stack.length-depth);
   return;
  }
  for(let i=depth+1;i<=stack.length;i++)history.pushState({budsDepth:i},'');
 });
}
history.scrollRestoration='manual';
window.addEventListener('popstate',event=>{
 if(rewinding){rewinding=false;requestRouteSync();return;}
 const stack=routeStack(),depth=event.state?.budsDepth||0;
 for(const layer of stack.slice(depth).reverse()){
  if(layer==='order')$('#orderDialog').close('Cancel');
  else if(layer==='joining'){joining=null;renderSettings();}
  else if(layer==='groups')$('#settingsBack').click();
  else if(layer==='settings')settings(false);
  else if(layer==='player')collapsePlayer();
  else navigate('library');
 }
 requestRouteSync();
});
function syncLayers(){
  const settingsOpen=!$('#settings').hidden;
  document.querySelector('main').inert=expanded||settingsOpen;
  $('#mini').inert=expanded;$('#mini').setAttribute('aria-hidden',String(settingsOpen));for(const control of $('#mini').querySelectorAll('button'))control.tabIndex=settingsOpen?-1:0;document.body.classList.toggle('settingsOverMini',settingsOpen&&!expanded&&!!selected());
  $('#expandedPlayer').inert=settingsOpen;
  $('#settingsBackdrop').hidden=!settingsOpen;
  $('#back').hidden=expanded||view==='library';
  $('#addToggle').hidden=expanded||view!=='library';
  document.querySelector('header').inert=settingsOpen||expanded;$('#back').inert=settingsOpen;$('#addToggle').inert=settingsOpen;
  document.body.classList.toggle('overlayOpen',expanded||settingsOpen);
  requestRouteSync();
}
function collapsePlayer(focus=true){expanded=false;$('#expandedPlayer').hidden=true;syncLayers();if(focus)$('#mini .miniOpen')?.focus({preventScroll:true});}
function sections(){
 for(const id of ['library','feed','queue','history'])$('#'+id).hidden=id!==view;
 const episodes=view==='feed'&&podcast(feedId)?visibleEpisodes(podcast(feedId)):[],ids=selection(),allSelected=episodes.length>0&&episodes.every(e=>ids.has(e.id));
 $('#back').hidden=view==='library';$('#addToggle').hidden=view!=='library';$('#context').textContent=view==='feed'?(ids.size?ids.size+(sv()?' markerade':' selected'):podcast(feedId)?.title||'Podcast'):view==='queue'?ui('Queue'):view==='history'?ui('Listening history'):'';
 $('#addPanel').hidden=view!=='library'||!state.addOpen;$('#addToggle').innerHTML=glyph(state.addOpen?'close':'add');$('#addToggle').setAttribute('aria-label',ui(state.addOpen?'Close add podcast':'Add podcast'));$('#back').innerHTML=glyph(ids.size?'close':'back');$('#back').setAttribute('aria-label',ui(ids.size?'Clear selection':'Back to library'));$('#feedTop').hidden=view!=='feed'&&!(view==='library'&&state.feeds.length);
 const targets=state.episodes.filter(e=>e.feedId===feedId&&ids.has(e.id));
 $('#feedTop').innerHTML=view==='feed'?`${ids.size?'':refreshTool(feedId)}${episodes.length?`<button class="tool" data-action="select-all" aria-label="${ui(allSelected?'Deselect all episodes':'Select all episodes')}"><span class="selectGlyph ${ids.size?'active':''}" aria-hidden="true">${allSelected?'✓':ids.size?'−':''}</span></button>`:''}${ids.size?`<details class="bulkMenu"><summary aria-label="${ui('Selected episode actions')}" >${glyph('more')}</summary><div class="actions">${targets.some(e=>offline.has(e.id)||downloads.has(e.id))?button('bulk-delete','Delete all selected'):''}${button('bulk-played','Mark as played')}${button('bulk-unplayed','Mark as unplayed')}${targets.some(e=>!offline.has(e.id)&&!downloads.has(e.id))?button('bulk-download','Download'):''}</div></details>`:tool('filter',podcast(feedId)?.hidePlayed?'Show played episodes':'Hide played episodes',podcast(feedId)?.hidePlayed?'eye-off':'eye')}`:view==='library'&&state.feeds.length?refreshTool():'';
 $('#settingsToggle').setAttribute('aria-label',ui(view==='feed'?'Podcast settings':'General settings'));syncContextTitle();
}
function syncContextTitle(){$('#context').classList.toggle('heroVisible',view==='feed'&&!selection().size&&window.scrollY<=96);}
window.addEventListener('scroll',syncContextTitle,{passive:true});

function blocks(){const used=new Set();const groups=state.groups.map(g=>g.filter(id=>podcast(id)&&!used.has(id)&&(used.add(id),true))).filter(g=>g.length);return [...groups,...state.feeds.filter(f=>!used.has(f.id)).map(f=>[f.id])];}
function renderLibrary(){
 if(groupMode&&!$('#settings').hidden)renderSettings();
 let html=!state.feeds.length&&!state.addOpen?`<div class="empty">${beans('emptyBeans')}<p>${ui('Add a podcast by its RSS feed URL.')}</p>${button('open-add','Add podcast')}</div>`:`<div class="covers">${state.feeds.map(f=>{const count=state.episodes.filter(e=>e.feedId===f.id&&!e.played).length;return `<div class="tile" data-feed="${escape(f.id)}"><button class="coverButton" draggable="true" data-action="feed" aria-label="${escape(f.title)}" title="${escape(f.title)}">${art(f.artwork,f.title)}${count?`<span class="count">${count>99?'99+':count}</span>`:''}</button><details class="coverMenu"><summary aria-label="${ui('Order')} ${escape(f.title)}">${glyph('more')}</summary><div class="actions">${button('cover-up','Move earlier')}${button('cover-down','Move later')}</div></details>${f.error?tool('refresh','Retry feed','warning','data-feed="'+escape(f.id)+'"'):''}</div>`}).join('')}</div>`;
 const saved=state.episodes.filter(e=>offline.has(e.id)).sort((a,b)=>a.published-b.published);if(saved.length)html+=`<details class="offlineList" ${state.offlineOpen===false?'':'open'}><summary>${ui('Downloaded')} <span class="groupRule"></span><span class="downloadedChevron" aria-hidden="true">${glyph('collapse')}</span></summary>${saved.map(e=>row(e,true)).join('')}</details>`;replaceContent($('#library'),html);
}
function refreshTool(id){
 const busy=id?refreshing.has(id):refreshing.size>0;
 return tool(id?'refresh':'refresh-all',busy?'Refreshing':id?'Refresh podcast':'Refresh podcasts','refresh',
  (id?'data-feed="'+escape(id)+'" ':'')+(busy?'disabled aria-busy="true"':''));
}
function renderFeed(){const f=podcast(feedId);if(!f){view='library';sections();renderLibrary();return;}const episodes=visibleEpisodes(f);replaceContent($('#feed'),`<div class="feedHeader" data-feed="${escape(f.id)}">${art(f.artwork,f.title)}<h1>${escape(f.title)}</h1></div><details class="feedDescription"><summary>${escape(f.description)}</summary><p>${escape(f.description)}</p></details>${f.error?`<div class="error feedError" data-feed="${escape(f.id)}">${libraryError(f.error,'refresh','Retry feed',button('recover-feed','Import feed XML','Import XML'))}</div>`:''}${episodes.length?episodes.slice(0,limit).map(e=>row(e)).join(''):`<p class="empty">${ui('No unplayed episodes. The eye shows played ones.')}</p>`}${episodes.length>limit?button('more','Show more episodes',`${sv()?'Visa nästa':'Show next'} ${Math.min(60,episodes.length-limit)}`):''}`);sections();}
function renderQueue(){const items=state.queue.map(find).filter(Boolean);replaceContent($('#queue'),`<h1>${ui('Queue')}</h1><p>${ui('Episodes play in this order, before playback groups.')}</p>${items.length?items.map((e,i)=>row(e,true,i)).join(''):`<p class="empty">${ui('Add episodes from their ••• actions. Your current episode keeps playing while you browse.')}</p>`}`);}
function renderHistory(){const items=state.episodes.filter(e=>e.lastPlayed||e.played).sort((a,b)=>(b.lastPlayed||0)-(a.lastPlayed||0));replaceContent($('#history'),`<h1>${ui('Listening history')}</h1>${items.length?items.slice(0,limit).map(e=>row(e,true)).join(''):`<p class="empty">${ui('Episodes you listen to or mark played appear here.')}</p>`}${items.length>limit?button('more','Show more history','Show more'):''}`);}
function render(){sections();if(view==='library')renderLibrary();else if(view==='feed')renderFeed();else if(view==='queue')renderQueue();else renderHistory();renderMini();syncLayers();}
function openEpisodeFeed(e){
 if(!e)return;
 if(!$('#settings').hidden)settings(false);
 if(expanded)collapsePlayer(false);
 if(view!=='feed'||feedId!==e.feedId)navigate('feed',e.feedId);
 const index=visibleEpisodes(podcast(e.feedId)).findIndex(ep=>ep.id===e.id);
 if(index>=limit){limit=60*Math.ceil((index+1)/60);renderFeed();}
 const row=$('#feed article[data-id="'+CSS.escape(e.id)+'"]');
 if(!row)return;
 row.scrollIntoView({block:'center'});
 row.querySelector('summary')?.focus({preventScroll:true});
}
function navigate(next,id){scrolls.set(viewKey,window.scrollY);loadedCounts.set(viewKey,limit);view=next;feedId=id||null;viewKey=next+(id||'');state.view=view;state.feedId=feedId;limit=loadedCounts.get(viewKey)||60;persist().catch(()=>{});render();window.scrollTo(0,scrolls.get(viewKey)||0);}
// Only use a browser's explicit output picker or already permitted speakers.
 // A selected sink stays attached to this audio element across queue transitions.
const devices=navigator.mediaDevices;
const canRoute=typeof audio.setSinkId==='function'&&!!devices;
let outputList=[],selectedOutput=null,outputMissing=false,outputFailure=null,choosingOutput=false;
function outputControl(){
 if(!canRoute||!devices.selectAudioOutput&&!outputList.length&&!selectedOutput)return '';
 const name=selectedOutput?.label||ui('System default');
 const options=outputList.map(device=>`<option value="${escape(device.deviceId)}" ${selectedOutput?.deviceId===device.deviceId?'selected':''}>${escape(device.label)}</option>`).join('');
 const choose=devices.selectAudioOutput?
   `<button data-action="pick-output">${ui('Audio output')}<small>${escape(name)}</small></button>
    ${selectedOutput?button('default-output','System default'):''}`:
   `<label>${ui('Audio output')}<select data-output>
     ${outputMissing?`<option disabled selected>${escape(name)}</option>`:''}
     <option value="">${ui('System default')}</option>${options}</select></label>`;
 return `<div class="audioOutput">${choose}
   ${outputMissing?`<p class="error" role="status">${ui('Audio output disconnected. Reconnect it or choose another output.')}</p>`:''}
   ${outputFailure&&devices.selectAudioOutput?libraryError(outputFailure,'retry-output','Retry'):outputFailure?`<p class="error">${ui(outputFailure.message)} · ${escape(outputFailure.details)}</p>`:''}</div>`;
}
function refreshOutputs(){
 if(!$('#settings').hidden&&!groupMode)renderSettings();
 if(expanded)renderPlayer();
}
function showMissingOutput(){
 if(!selected()){
   if($('#settings').hidden)settings(true);
   return;
 }
 if(!expanded&&$('#settings').hidden){expanded=true;renderPlayer();}
 if(expanded&&$('#settings').hidden){
   $('#playerMenu').open=true;
   $('#playerMenu .audioOutput button,#playerMenu [data-output]')?.focus({preventScroll:true});
 }
}
async function scanOutputs(){
 if(!canRoute||!devices.enumerateDevices)return;
 try{
   const list=await devices.enumerateDevices();
   outputList=list.filter(d=>d.kind==='audiooutput'&&d.deviceId&&d.label&&!['default','communications'].includes(d.deviceId));
   outputMissing=!!selectedOutput&&!list.some(d=>d.kind==='audiooutput'&&d.deviceId===selectedOutput.deviceId);
   if(outputMissing&&!audio.paused){
     audio.pause();
     showMissingOutput();
   }
   refreshOutputs();
 }catch{/* The browser may only expose the native output chooser. */}
}
async function chooseOutput(id){
 if(choosingOutput)return;
 choosingOutput=true;
 outputFailure=null;
 try{
   const target=id===undefined?await devices.selectAudioOutput():outputList.find(d=>d.deviceId===id);
   if(id&&!target)return;
   await audio.setSinkId(target?.deviceId||'');
   selectedOutput=target?.deviceId?target:null;
   outputMissing=false;
 }catch(error){
   if(error.name!=='AbortError')outputFailure={message:'Couldn’t switch audio output',details:error.message};
 }finally{
   choosingOutput=false;
   refreshOutputs();
 }
}
if(canRoute){
 devices.addEventListener('devicechange',scanOutputs);
 if(!devices.selectAudioOutput)scanOutputs();
}
function renderSettings(){
 requestRouteSync();
 const f=podcast(settingsTarget);$('#settings').classList.toggle('groupsMode',groupMode);$('#settingsArt').innerHTML=f&&!groupMode?art(f.artwork,f.title):'';$('#settingsTitle').textContent=groupMode?ui('Playback groups'):f?.title||ui('Settings');$('#settingsBack').hidden=!groupMode;$('#settingsBeans').innerHTML=beans();
 $('#browserSettings').hidden=groupMode;
 if(groupMode){replaceContent($('#settingsContent'),`${joining?`<div class="joining">${ui('Group with')} ${escape(podcast(joining)?.title)} ${button('cancel-group','Cancel grouping','Cancel')}</div>`:`<details class="groupHelp"><summary>${ui('How to group')}</summary><p>${ui('Hold and drag onto a podcast to group. Drop near its top or bottom to set priority, or into a gap to separate. After the current podcast finishes, the group plays from the top.')}</p></details>`}${blocks().map(g=>`<div class="playbackGap" data-before="${escape(g[0])}"></div><div class="playbackBlock ${g.length>1?'grouped':''}" data-block="${escape(g[0])}">${g.map(id=>{const p=podcast(id);return `<div class="groupRow ${joining===id?'source':''}" data-feed="${escape(id)}" draggable="true">${joining?`<button class="groupTarget" data-action="join">${art(p.artwork,p.title)}<span>${escape(p.title)}</span></button>`:`<details class="groupActions"><summary>${art(p.artwork,p.title)}<span>${escape(p.title)}</span></summary><div class="actions">${g.indexOf(id)>0||(g.length===1&&blocks().findIndex(block=>block.includes(id))>0)?button('feed-up','Move earlier'):''}${g.indexOf(id)<g.length-1||(g.length===1&&blocks().findIndex(block=>block.includes(id))<blocks().length-1)?button('feed-down','Move later'):''}${state.feeds.length>1?button('start-group','Group with another podcast'):''}${g.length>1?button('ungroup','Remove from group'):''}</div></details>`}</div>`}).join('')}</div>`).join('')||`<p class="empty">${ui('Subscribed podcasts will appear here.')}</p>`}${state.feeds.length?'<div class="playbackGap endGap" data-before=""></div>':''}`);return;}
 const value=effective(state,f,'speed');
 const label=key=>ui({order:'Newest first',speed:'Playback speed',continue:'Autoplay next',autoDownload:'Download new episodes',deleteFinished:'Delete after playback'}[key]);
 function reset(key){
  if(f?.overrides?.[key]==null)return '';
  const fallback=state.preferences[key];
  const text=key==='speed'?speedLabel(fallback):ui((key==='order'?fallback==='newest':fallback)?'On':'Off');
  return button('reset-'+key,ui('Use default for')+' '+label(key)+', '+text,ui('Use default')+' ('+text+')','class="reset"');
 }
 function toggleRow(key){
  const v=effective(state,f,key),checked=key==='order'?v==='newest':v;
  return `<div class="setting">
   <label for="${key}">${label(key)}</label>
   <input type="checkbox" role="switch" id="${key}" data-setting="${key}" ${checked?'checked':''}>
   ${reset(key)}
  </div>`;
 }
 const heading=(name,icon)=>`<h3 class="ruleLabel">${glyph(icon)}${ui(name)}<span class="groupRule"></span></h3>`;
 replaceContent($('#settingsContent'),`
  ${heading('Playback','playback')}
  <div class="settingLabel"><span>${label('speed')}</span>${reset('speed')}</div>
  ${speedControl(value,'settingsSpeed')}
  ${toggleRow('order')}
  ${f?'':toggleRow('continue')+outputControl()}
  ${heading('Downloads','download')}
  ${toggleRow('autoDownload')}
  ${toggleRow('deleteFinished')}
  <button class="actionRow groupsLink" data-action="arrange-groups">${glyph('groups')}<span>${ui('Playback groups')}${f?`<small>${ui('All podcasts')}</small>`:''}</span>${glyph('forward')}</button>
  ${f?`<div data-feed="${escape(f.id)}">
   ${heading('Episodes','list')}
   ${button('mark-all-played','Mark all played')}
   ${button('mark-all-unplayed','Mark all unplayed')}
   ${heading('Subscription','rss')}
   <button class="feedUrl" aria-label="${ui('Copy feed URL')}" data-action="copy-feed"><span>${ui('Feed URL')}</span>${escape(f.url)}</button>
   ${button('unsubscribe','Unsubscribe')}
  </div>`:`<label class="language">${ui('App language')}<select id="language"><option lang="en" value="en">English</option><option lang="sv" value="sv" ${sv()?'selected':''}>Svenska</option></select></label>`}
 `);
}
function refreshPreferences(){
 if(selected())audio.playbackRate=effective(state,currentFeed(),'speed');
 persist().catch(()=>{});
 renderSettings();
 if(view==='feed')renderFeed();
 if(expanded)renderPlayer();
}
function editPreference(key,value){
 const f=podcast(settingsTarget);
 if(f)f.overrides[key]=value;
 else if(key==='order'){
  if(state.feeds.some(show=>show.overrides?.order!=null)){
   const dialog=$('#orderDialog');
   dialog.dataset.order=value;
   dialog.querySelector('h2').textContent=ui('Update custom orders too?');
   dialog.querySelector('p').textContent=ui(value==='newest'?'The new default will be newest first.':'The new default will be oldest first.');
   for(const action of dialog.querySelectorAll('button'))action.textContent=ui(action.value);
   $('#order').checked=state.preferences.order==='newest';
   dialog.returnValue='';
   dialog.showModal();requestRouteSync();
   return;
  }
  changeOrder(state,value,false);
 }else state.preferences[key]=value;
 refreshPreferences();
}
$('#orderDialog').onclose=event=>{
 requestRouteSync();
 const dialog=event.target;
 if(['Keep custom','Update all'].includes(dialog.returnValue)){
  changeOrder(state,dialog.dataset.order,dialog.returnValue==='Update all');
  refreshPreferences();
 }
 $('#order')?.focus({preventScroll:true});
};
function settings(open){const wasOpen=!$('#settings').hidden;$('#settings').hidden=!open;$('#settingsToggle').setAttribute('aria-expanded',String(open));if(open&&!wasOpen){settingsTarget=expanded?selected()?.feedId:view==='feed'?feedId:null;
 if(!undoAction&&$('#notice').dataset.transient==='true')$('#notice').replaceChildren();groupMode=false;joining=null;}syncLayers();if(open){renderSettings();$('#settings').scrollTop=settingsScrolls.get(settingsTarget||'general')||0;$('#settingsClose').focus({preventScroll:true});}else{settingsScrolls.set(groupMode?'groups':settingsTarget||'general',$('#settings').scrollTop);groupMode=false;joining=null;(expanded?$('#playerMenu summary'):$('#settingsToggle'))?.focus({preventScroll:true});}}
function timerLabel(){
 return sleepEnd?ui('End of episode'):sleep?clock(Math.ceil(sleep)):ui('Off');
}
function shortTimer(){
 return sleepEnd?ui('End'):sleep>=60?Math.ceil(sleep/60)+'m':sleep?Math.ceil(sleep)+'s':'';
}
function timerMenu(){
 const active=sleepEnd||sleep;
 return `<details class="timerMenu">
  <summary class="tool" data-action="timer-toggle" aria-label="${ui('Sleep timer')} · ${timerLabel()}">
   ${glyph('sleep')}<span>${shortTimer()}</span>
  </summary>
  <div class="actions">
   ${active?`<output class="time">${timerLabel()}</output>`:''}
   ${[5,15,30,60].map(n=>button('timer-set',n+' min',n+' min','data-minutes="'+n+'"')).join('')}
   ${button('timer-end','End of episode')}
   ${sleep?button('timer-add','Add 5 minutes','+5 min'):''}
   ${active?button('timer-off','Turn sleep timer off','Off'):''}
  </div>
 </details>`;
}
function sleepStopActions(){
 const choice=sleepFinish(state,offline);
 if(!choice)return '';
 return `<div class="sleepStop"><span>${ui('Sleep timer ended. Play starts over.')}
  ${choice.removes?ui('Finishing deletes this download.'):''}</span>
  ${button('finish-sleep',choice.next?'Finish and continue':'Finish episode',undefined,
    'data-choice="'+escape(JSON.stringify(choice))+'"')}</div>`;
}
function renderMini(){
 const e=selected();
 $('#mini').hidden=!e;
 if(!e)return;
 const f=podcast(e.feedId);
 replaceContent($('#mini'),`
  <span id="miniProgress" style="--heard:${percentage(e.position,e.duration)}%"></span>
  ${coverLink(e,f,f.artwork||e.artwork)}
  <button class="miniOpen" data-action="expand" aria-label="${ui('Expand player')} · ${escape(e.title)}">
   <strong>${escape(e.title)}</strong>
   <span class="miniCaption time">
    <span id="miniPosition">${clock(e.position)}</span>
    ${sleep||sleepEnd?`<span id="miniTimer" aria-label="${ui('Sleep timer')} · ${timerLabel()}">${glyph('sleep')}<span>${shortTimer()}</span></span>`:
      `<span id="miniRemaining">${e.duration?'−'+clock(Math.max(0,e.duration-e.position)):''}</span>`}
   </span>
  </button>
  <button class="play" data-action="current-play" aria-label="${ui(audio.paused?'Play':'Pause')} ${sv()?'aktuellt avsnitt':'current episode'}">${playSymbol(!audio.paused)}</button>`);
 syncLayers();
}
function renderPlayer(){const e=selected();if(!e){collapsePlayer(false);return;}const f=podcast(e.feedId);$('#expandedPlayer').hidden=!expanded;syncLayers();if(!expanded)return;replaceContent($('#expandedPlayer'),`<div class="playerTop">${tool('collapse','Collapse player','collapse')}${beans()}<div class="playerTopSpace"></div>${timerMenu()}<details class="speedMenu"><summary aria-label="${ui('Change playback speed')}" >${speedLabel(effective(state,f,'speed'))}</summary><div class="speedPopover"><div class="settingLabel">${ui('Speed for')} ${escape(f?.title)} ${f.overrides?.speed!=null?button('player-reset-speed','Use default playback speed',`${ui('Use default')} (${speedLabel(state.preferences.speed)})`):''}</div>${speedControl(effective(state,f,'speed'),'playerSpeed')}</div></details><details id="playerMenu"><summary class="tool" aria-label="${ui('Episode settings')}" >${glyph('settings')}</summary><div class="actions">${button('player-feed',(sv()?'Gå till ':'Go to ')+f?.title)}${button('player-settings','Podcast settings')}${outputControl()}<span data-id="${escape(e.id)}">${downloads.has(e.id)?button('cancel-download','Cancel download'):button(offline.has(e.id)?'finish-delete':'download',offline.has(e.id)?'Finish and delete download':'Download')}${button('mark',e.played?'Mark unplayed':'Mark played')}</span></div></details></div><div class="playerMain"><div class="playerContent">${art(e.artwork||f?.artwork,e.title,'heroArt')}<div class="playerWords"><h1>${escape(e.title)}</h1><button class="textLink" data-action="player-feed">${escape(f?.title)}  ›</button><details class="playerNotes"><summary>${escape(e.description)}</summary><p>${escape(e.description)}</p></details></div></div><div class="playerBottom">${playerError?libraryError(playerError,'retry-play','Retry playback'):''}${sleepStopActions()}<div class="transport">${skipButton(-60)}${skipButton(-15)}<button class="play" data-action="current-play" aria-label="${ui(audio.paused?'Play':'Pause')} ${sv()?'aktuellt avsnitt':'current episode'}">${playSymbol(!audio.paused)}</button>${skipButton(30)}${skipButton(60)}</div>${returnPoint?.id===e.id?`<div class="seekReturn">${button('return-seek',ui('Return to')+' '+clock(returnPoint.position))}${tool('dismiss-return','Dismiss return point','close')}</div>`:''}<label class="seekLabel">${ui('Episode position')}<input id="seek" type="range" style="--progress:${Math.min(100,(e.position||0)/(e.duration||Infinity)*100)}%" min="0" max="${Number.isFinite(audio.duration)?audio.duration:e.duration||1}" step="1" value="${e.position||0}" aria-valuetext="${clock(e.position)}"></label><div class="times"><span id="elapsed">${clock(e.position)}</span><span id="remaining">−${clock(Math.max(0,(Number.isFinite(audio.duration)?audio.duration:e.duration||0)-(e.position||0)))}</span></div></div></div>`);}
function syncPlayer(){const e=selected();if(!e||$('#seek')?.dataset.origin!==undefined)return;const pos=audio.currentTime||e.position||0;const end=Number.isFinite(audio.duration)?audio.duration:e.duration||0;for(const id of ['miniPosition','elapsed'])if($('#'+id))$('#'+id).textContent=clock(pos);for(const id of ['remaining','miniRemaining'])if($('#'+id))$('#'+id).textContent=end?'−'+clock(Math.max(0,end-pos)):'';if($('#seek')&&$('#seek').dataset.origin===undefined){$('#seek').max=end||1;$('#seek').value=pos;$('#seek').setAttribute('aria-valuetext',clock(pos));}if($('#miniProgress'))$('#miniProgress').style.setProperty('--heard',percentage(pos,end)+'%');if($('#seek')&&$('#seek').dataset.origin===undefined)$('#seek').style.setProperty('--progress',Math.min(100,pos/(end||Infinity)*100)+'%');
 for(const row of document.querySelectorAll('.episode[data-id="'+CSS.escape(e.id)+'"]')){
   const meta=row.querySelector('.meta');
   if(meta)meta.innerHTML=episodeMeta(e);
   const progress=row.querySelector('.rowProgress');
   if(progress){
    progress.hidden=!episodeStarted(e);
    progress.style.setProperty('--heard',percentage(pos,end)+'%');
   }
 }
 const label=ui('Sleep timer')+' · '+timerLabel();
 for(const target of document.querySelectorAll('.timerMenu summary,#miniTimer')){
   target.setAttribute('aria-label',label);
   target.querySelector('span').textContent=shortTimer();
 }
 if($('.timerMenu output'))$('.timerMenu output').textContent=timerLabel();
}
function failPlayback(err){
 if(!selected()||playerError)return;
 loading=false;
 pendingStart=false;
 lastTick=null;
 const message=err?.name==='NotAllowedError'?'Press Play to continue. Your browser blocked automatic playback.':
   offline.has(state.current)?'Buds couldn’t read this download. Retry uses the saved copy.':'Couldn’t play this episode';
 playerError={message,details:audio.error?.message||err?.message};
 render();renderPlayer();
 if(!expanded&&!$('#'+view+' article.current'))notice(ui(message));
}
async function requestPlay(generation){
 if(outputMissing){showMissingOutput();return;}
 pendingStart=true;
 try{await audio.play();}
 catch(err){
   if(generation!==loadGeneration||err.name==='AbortError')return;
   failPlayback(err);
 }
}
async function loadEpisode(e,play=true){
 if(!e)return;
 if(play&&outputMissing){showMissingOutput();return;}
 const generation=++loadGeneration;
 recordPosition();
 loading=true;
 pendingStart=play;
 audio.pause();
 audio.onloadedmetadata=null;
 audio.removeAttribute('src');
 audio.load();
 if(state.current!==e.id){sleepEnd=false;returnPoint=null;state.sleepStoppedAtEnd=null;}
 timerStoppedEpisode=null;lastTick=null;state.current=e.id;
 const restart=play&&(e.played||state.sleepStoppedAtEnd===e.id||e.duration&&e.position>=e.duration);
 playerError='';
 if(objectUrl){URL.revokeObjectURL(objectUrl);objectUrl='';}
 let blob=null;
 if(offline.has(e.id)){
   try{
     blob=await db.get('audio',e.id);
     if(!blob)offline.delete(e.id);
   }catch(err){
     if(generation===loadGeneration)failPlayback(err);
     return;
   }
 }
 if(generation!==loadGeneration)return;
 objectUrl=blob?URL.createObjectURL(blob):'';
 audio.onloadedmetadata=()=>{
   if(generation!==loadGeneration)return;
   loading=false;
   if(!restart&&e.position>0&&Number.isFinite(audio.duration)){
     const stopped=state.sleepStoppedAtEnd===e.id;
     audio.currentTime=stopped?audio.duration:Math.min(e.position,Math.max(0,audio.duration-1));
   }
   if(Number.isFinite(audio.duration))e.duration=audio.duration;
   syncPlayer();
 };
 audio.src=objectUrl||webUrl(e.audio);
 audio.playbackRate=Number(effective(state,podcast(e.feedId),'speed'))||1;
 if('mediaSession' in navigator){try{navigator.mediaSession.metadata=new MediaMetadata({title:e.title,artist:podcast(e.feedId)?.title,artwork:webUrl(e.artwork||podcast(e.feedId)?.artwork)?[{src:webUrl(e.artwork||podcast(e.feedId)?.artwork)}]:[]});}catch{}}
 persist().catch(()=>{});render();renderPlayer();
 if(play)await requestPlay(generation);
}
function recordPosition(){
 const e=selected();
 if(e&&!e.played&&!loading&&!pendingStart&&!playerError&&audio.readyState&&audio.src){
   e.position=audio.currentTime||0;
   if(Number.isFinite(audio.duration))e.duration=audio.duration;
   scheduleSave();
 }
}
async function toggle(){
 const e=selected();
 if(!e)return;
 if(!audio.paused){pendingStart=false;audio.pause();return;}
 if(e.played||audio.ended||playerError||state.sleepStoppedAtEnd===e.id||!audio.src){await loadEpisode(e);return;}
 await requestPlay(loadGeneration);
}
function stopForTimer(message) {
 timerStoppedEpisode=state.current;
 if(audio.ended)state.sleepStoppedAtEnd=state.current;
 sleepEnd=false;
 sleep=0;
 lastTick=null;
 audio.pause();
 recordPosition();
 persist().catch(()=>{});
 if(!audio.ended||!expanded)notice(message);
 render();
 renderPlayer();
}
function countListening() {
 if(lastTick===null)return;
 const now=performance.now();
 if(sleep>0){
  sleep=Math.max(0,sleep-(now-lastTick)/1000);
  if(sleep===0){stopForTimer('Sleep timer finished. Your position is saved.');return;}
 }
 lastTick=now;
}
audio.addEventListener('playing',()=>{
 const e=selected();
 if(!e||audio.paused||!audio.readyState)return;
 if(pendingStart){
   // Writes from a competing failed download never roll back a successful listen.
   pendingStart=false;
   beginListening(e);
   if(state.sleepStoppedAtEnd===e.id)e.position=0;
   state.sleepStoppedAtEnd=null;
   playerError='';
   persist().catch(()=>{});render();renderPlayer();
 }
 timerStoppedEpisode=null;lastTick=performance.now();
});
for(const event of ['waiting','pause'])audio.addEventListener(event,()=>{countListening();lastTick=null;});
audio.addEventListener('timeupdate',()=>{recordPosition();countListening();syncPlayer();});
for(const name of ['play','pause'])audio.addEventListener(name,()=>{recordPosition();renderMini();renderPlayer();document.querySelectorAll('.episode').forEach(el=>{if(el.dataset.id===state.current){const b=el.querySelector('[data-action=play]');if(!b)return;b.innerHTML=playSymbol(!audio.paused);b.setAttribute('aria-label',ui(audio.paused?'Play':'Pause')+' '+selected()?.title);}});if('mediaSession'in navigator)navigator.mediaSession.playbackState=audio.paused?'paused':'playing';});
audio.addEventListener('error',()=>{if(audio.error&&audio.src)failPlayback(audio.error);});
audio.addEventListener('ended',async()=>{
 const e=selected();
 if(!e||loading||!audio.ended||e.played||state.sleepStoppedAtEnd===e.id)return;
 countListening();
 lastTick=null;
 if(timerStoppedEpisode===e.id)return;
 if(sleepEnd){stopForTimer('Sleep timer finished at the end of the episode.');return;}
 await finishEpisode(e);
});
async function finishEpisode(e){
 const library=state,generation=loadGeneration;
 returnPoint=null;
 state.sleepStoppedAtEnd=null;
 e.played=true;
 e.position=e.duration||audio.currentTime;
 state.queue=state.queue.filter(id=>id!==e.id);
 const next=nextEpisode(state,e.id,offline);
 try{await persist();}catch{return;}
 if(state!==library)return;
 await deleteFinished([e.id]);
 if(state.current!==e.id||generation!==loadGeneration||!e.played)return;
 if(state.preferences.continue&&next)await loadEpisode(find(next));
 else{render();renderPlayer();}
}
if('mediaSession'in navigator)for(const [action,handler]of Object.entries({play:()=>toggle(),pause:()=>audio.pause(),seekbackward:()=>seek(-15),seekforward:()=>seek(30),nexttrack:()=>{const n=nextEpisode(state,state.current,offline);if(n)loadEpisode(find(n));},seekto:d=>{if(Number.isFinite(d.seekTime)){seekTo(d.seekTime);}}})){try{navigator.mediaSession.setActionHandler(action,handler);}catch{}}
function seekTo(position){
 if(!Number.isFinite(audio.duration))return;
 audio.currentTime=Math.max(0,Math.min(audio.duration,position));
 const wasStopped=state.sleepStoppedAtEnd===state.current;
 if(audio.currentTime<audio.duration){timerStoppedEpisode=null;state.sleepStoppedAtEnd=null;}
 recordPosition();
 if(wasStopped)renderPlayer();
 syncPlayer();
}
function seek(delta){seekTo(audio.currentTime+delta);}
function networkFailure(e){
 const message=networkMessage(e);
 return {message:Object.hasOwn(swedish,message)?message:'Couldn’t refresh this podcast',details:e.message};
}
function networkMessage(e){return e.name==='TimeoutError'?'Feed request timed out. Retry when connected.':e instanceof TypeError?'Browser request blocked or host unreachable. Retry, use an official HTTPS feed, or import XML.':e.message;}
async function subscribe(url,xml){const normalized=webUrl(url);if(!normalized){$('#addError').textContent=ui('Enter a valid HTTPS RSS or Atom feed URL first.');return;}const existing=state.feeds.find(f=>f.url===normalized);if(existing&&!xml){navigate('feed',existing.id);return;}$('#subscribe').disabled=true;$('#subscribe').textContent='…';$('#addError').textContent='';try{const parsed=xml?parseFeed(xml,normalized):await fetchFeed(normalized);const f=existing||{id:crypto.randomUUID(),url:normalized,overrides:{},hidePlayed:true};Object.assign(f,{title:parsed.title,description:parsed.description,artwork:parsed.artwork||f.artwork,error:'',refreshedAt:Date.now()});if(!existing)state.feeds.push(f);
 const added=mergeRefresh(state,f,parsed.episodes);state.draft='';$('#feedUrl').value='';await persist();saveNew(added);$('#addError').textContent='';notice((existing?ui('Updated'):ui('Added'))+' '+f.title);render();$('#feedUrl').focus();}catch(e){$('#addError').textContent=ui(networkMessage(e));throw e;}finally{$('#subscribe').textContent=ui('Add');$('#subscribe').disabled=!$('#feedUrl').value.trim();}}
// Auto-download only on a successful refresh after the initial archive.
// Serialize these transfers to limit memory while leaving manual actions reachable.
const waiting=new Map();
let draining=false;
async function saveNew(ids){
 for(const id of ids)waiting.set(id,podcast(find(id)?.feedId));
 if(draining)return;
 draining=true;
 try{
  for(const [id,f] of waiting){
   waiting.delete(id);
   const ep=find(id);
   if(ep&&!ep.played&&f===podcast(ep.feedId)&&effective(state,f,'autoDownload'))await download(id,true);
  }
 }finally{draining=false;}
}
async function refresh(id){
 const f=podcast(id);
 if(!f||refreshing.has(id))return;
 refreshing.add(id);f.refreshAttemptedAt=Date.now();render();
 let added=[];
 try{
  const parsed=await fetchFeed(f.url);
  if(podcast(id)!==f)return;
  Object.assign(f,{title:parsed.title,description:parsed.description,artwork:parsed.artwork||f.artwork,error:'',refreshedAt:Date.now()});
  added=mergeRefresh(state,f,parsed.episodes);
 }catch(e){f.error=networkFailure(e);}
 finally{
  refreshing.delete(id);render();
  if(podcast(id)===f){
   try{await persist();saveNew(added);}catch{/* persist reports a recovery action */}
  }
 }
}
async function download(id,automatic=false){
 if(downloads.has(id)||offline.has(id))return;
 const e=find(id);
 if(!e)return;
 const feed=podcast(e.feedId),ctrl=new AbortController(),timeout=setTimeout(()=>ctrl.abort('timeout'),10*60*1000);
 const job={ctrl,replay:e.played&&!automatic};
  downloads.set(id,job);e.downloadError='';e.retryDownload=false;
 render();renderPlayer();
 try{
  const r=await fetch(e.audio,{signal:ctrl.signal,credentials:'omit',referrerPolicy:'no-referrer'});
  if(!r.ok||r.type==='opaque')throw Error('HTTP '+r.status);
  const contentType=r.headers.get('content-type')||'';
  if(/text\/html|application\/(xml|json)/i.test(contentType))throw Error('The host returned a page instead of audio.');
  const length=Number(r.headers.get('content-length')),max=250*1024*1024;
  if(length>max)throw Error('Audio exceeds the 250 MB offline limit.');
  const reader=r.body.getReader(),chunks=[];
  let size=0;
  try{
   while(true){
    const {done,value}=await reader.read();
    if(done)break;
    size+=value.length;
    if(size>max)throw Error('Audio exceeds the 250 MB offline limit.');
    chunks.push(value);
    const progress=$('[data-id="'+CSS.escape(id)+'"] [data-action=cancel-download]');
    if(progress&&length)progress.style.setProperty('--saved',Math.min(100,size/length*100)+'%');
   }
  }finally{await reader.cancel();}
  if(!size)throw Error('The audio file is empty.');
  if(ctrl.signal.aborted||feed!==podcast(e.feedId)||!find(id)||automatic&&find(id).played)return;
  await db.put('audio',id,new Blob(chunks,{type:contentType||'audio/mpeg'}));
  if(ctrl.signal.aborted||feed!==podcast(e.feedId)||!find(id)){
   await db.put('audio',id,undefined);
   return;
  }
  offline.add(id);
  const saved=find(id);
  if(saved.played&&job.replay){saved.played=false;saved.position=0;}
  navigator.storage?.persist?.().catch(()=>{});
  if(!automatic&&!undoAction)notice(ui('Audio saved in this browser.'));
 }catch(err){
  if(find(id)&&feed===podcast(e.feedId)&&(!ctrl.signal.aborted||ctrl.signal.reason==='timeout')){
    const message=ctrl.signal.reason==='timeout'?'Download timed out.':err.name==='QuotaExceededError'?'Browser storage is full. Delete another download and retry.':
      Object.hasOwn(swedish,err.message)?err.message:'Couldn’t download this episode';
    e.downloadError={message,details:err.message};
    e.retryDownload=job.replay&&e.played;
  }
 }finally{
  clearTimeout(timeout);downloads.delete(id);persist().catch(()=>{});render();renderPlayer();
 }
}
async function removeAudio(id){
 waiting.delete(id);downloads.get(id)?.ctrl.abort();
 if(!offline.has(id))return;
 // An object URL held by the current player remains valid until its source changes.
 await db.put('audio',id,undefined);
 offline.delete(id);
}
// The full player's finish action advances only within this podcast.
 // Ordinary row removal keeps progress, queue membership and played status.
async function finishAndDelete(e){
 if(!e||e!==selected()||!offline.has(e.id))return;
 const generation=loadGeneration;
 await removeAudio(e.id);
 if(generation!==loadGeneration||e!==selected())return;
 const next=sorted(state,podcast(e.feedId),state.episodes.filter(other=>
   other.feedId===e.feedId&&other.id!==e.id&&offline.has(other.id)&&!other.played))[0];
 const continuing=!audio.paused&&state.preferences.continue;
 audio.pause();
 e.played=true;e.downloadError='';e.retryDownload=false;
 state.queue=state.queue.filter(id=>id!==e.id);
 state.sleepStoppedAtEnd=null;
 if(next){
   await loadEpisode(next,continuing);
 }else{
   ++loadGeneration;
   pendingStart=false;loading=false;playerError='';state.current=null;
   sleepEnd=false;returnPoint=null;lastTick=null;
   audio.removeAttribute('src');audio.load();
   if(objectUrl)URL.revokeObjectURL(objectUrl);
   objectUrl='';
   collapsePlayer(false);
   navigate('feed',e.feedId);
 }
}
async function deleteFinished(ids){
 for(const id of ids){
  const ep=find(id);
  if(ep?.played&&effective(state,podcast(ep.feedId),'deleteFinished')){
   try{await removeAudio(id);}
   catch(err){notice(ui('Could not delete download')+' · '+ep.title+' · '+err.message);}
  }
 }
 render();renderPlayer();
}
function deletionMessage(n){
 return sv()?`Då tas även ${n===1?'ett hämtat avsnitt':n+' hämtade avsnitt'} bort.`:
  `This also deletes ${n} downloaded ${n===1?'episode':'episodes'}.`;
}
async function fullscreen(){if(!document.fullscreenEnabled){notice('Fullscreen is not supported in this browser. Use its own fullscreen or Add to Home Screen option if available.');return;}try{if(document.fullscreenElement)await document.exitFullscreen();else await document.documentElement.requestFullscreen();}catch(error){notice('This browser did not allow fullscreen. Try its fullscreen menu. '+error.message);}}
document.addEventListener('fullscreenchange',updateFullscreen);
function updateFullscreen(){const on=!!document.fullscreenElement;$('#fullToggle').innerHTML=glyph('full')+'<span>'+(ui(on?'Exit fullscreen':'Fullscreen'))+'</span>';$('#fullToggle').setAttribute('aria-label',ui(on?'Exit fullscreen':'Fullscreen'));$('#fullToggle').title=ui(on?'Exit fullscreen':'Fullscreen')+(on?' · Esc':'');}
$('#fullToggle').onclick=fullscreen;$('#settingsToggle').onclick=()=>settings($('#settings').hidden);$('#settingsClose').onclick=()=>settings(false);$('#settingsBackdrop').onclick=()=>settings(false);$('#addToggle').onclick=()=>{state.addOpen=!state.addOpen;render();if(state.addOpen)$('#feedUrl').focus();scheduleSave();};$('#back').onclick=()=>{if(selection().size){selections.set(feedId,new Set());scheduleSave();render();}else navigate('library');};$('#feedUrl').value=state.draft||'';$('#subscribe').disabled=!$('#feedUrl').value.trim();$('#feedUrl').oninput=e=>{state.draft=e.target.value;$('#subscribe').disabled=!e.target.value.trim();$('#addError').textContent='';scheduleSave();};$('#addForm').onsubmit=e=>{e.preventDefault();subscribe($('#feedUrl').value).catch(()=>{});};
$('#feedFile').onchange=async e=>{const file=e.target.files[0];if(!file)return;if(file.size>32*1024*1024){$('#addError').textContent=ui('Feed file exceeds 32 MB.');return;}await subscribe($('#feedUrl').value,await file.text()).catch(()=>{});e.target.value='';};
document.addEventListener('change',e=>{
 const t=e.target,key=t.dataset.setting;
 if(t.matches('[data-output]'))chooseOutput(t.value);
 if(key)editPreference(key,key==='order'?(t.checked?'newest':'oldest'):t.checked);
 if(t.id==='language'){
  state.preferences.language=t.value;
  applyLanguage();render();refreshPreferences();
 }
 if(t.id==='playerSpeed'||t.id==='settingsSpeed')setSpeed(Number(t.value),t.id==='playerSpeed');
 if(t.id==='seek'){
  const target=Number(t.value);
  const position=Number(t.dataset.origin??audio.currentTime);
  if(!returnPoint&&Math.abs(target-position)>=60)returnPoint={id:state.current,position};
  seekTo(target);renderPlayer();syncPlayer();
 }
});
document.addEventListener('input',e=>{
 const t=e.target;
 if(t.id==='seek'){
  t.dataset.origin??=audio.currentTime;
  const pos=Number(t.value);
  $('#elapsed').textContent=clock(pos);$('#remaining').textContent='−'+clock(t.max-pos);
  t.setAttribute('aria-valuetext',clock(pos));
  t.style.setProperty('--progress',100*pos/t.max+'%');
 }else if(t.id==='playerSpeed'||t.id==='settingsSpeed'){
  const slider=t.closest('.speedRange');
  slider.style.setProperty('--progress',(t.value-.5)/2.5*100+'%');
  slider.parentNode.querySelector('output').textContent=speedLabel(t.value);
  slider.querySelectorAll('.speedTick').forEach((tick,i)=>tick.classList.toggle('passed',.5+i*.25<=t.value));
  t.setAttribute('aria-valuetext',speedLabel(t.value));
 }
});
document.addEventListener('toggle',e=>{if(e.target.classList?.contains('offlineList')){state.offlineOpen=e.target.open;scheduleSave();}},true);
document.addEventListener('click',async event=>{const b=event.target.closest('[data-action]');if(!b)return;const a=b.dataset.action,el=b.closest('[data-id]'),id=el?.dataset.id,e=find(id),fId=b.dataset.feed||b.closest('[data-feed]')?.dataset.feed;try{switch(a){case'open-add':state.addOpen=true;render();$('#feedUrl').focus();scheduleSave();break;case'open-settings':settings(true);break;case'feed':navigate('feed',fId);break;case'refresh':await refresh(fId);break;case'refresh-all':await Promise.all(state.feeds.map(f=>refresh(f.id)));break;case'recover-feed':navigate('library');state.addOpen=true;state.draft=podcast(fId).url;$('#feedUrl').value=state.draft;render();$('#addError').textContent=ui(podcast(fId).error?.message||podcast(fId).error||'');$('#addPanel details').open=true;$('#feedFile').focus();scheduleSave();break;case'more':limit+=60;if(view==='feed')renderFeed();else renderHistory();break;case'play':if(id===state.current)await toggle();else await loadEpisode(e);break;case'current-play':await toggle();break;case'retry-play':await loadEpisode(selected());break;case'expand':expanded=true;renderPlayer();if(!$('#settings').hidden)$('#settingsClose').focus({preventScroll:true});else $('#expandedPlayer button').focus();break;case'collapse':collapsePlayer();break;case'player-feed':openEpisodeFeed(selected());break;case'episode-feed':openEpisodeFeed(e);break;case'player-settings':settings(true);break;case'skip':seek(Number(b.dataset.seconds));break;case'queue':state.queue=state.queue.includes(id)?state.queue.filter(x=>x!==id):[...state.queue,id];scheduleSave();render();renderPlayer();break;case'queue-up':case'queue-down':{const i=state.queue.indexOf(id),j=i+(a==='queue-up'?-1:1);if(j>=0&&j<state.queue.length)[state.queue[i],state.queue[j]]=[state.queue[j],state.queue[i]];scheduleSave();renderQueue();break;}case'mark':markEpisode(e);break;case'download':download(id);break;case'cancel-download':downloads.get(id)?.ctrl.abort();break;case'finish-delete':await finishAndDelete(e);break;case'delete-audio':await removeAudio(id);render();renderPlayer();break;case'show-queue':navigate('queue');break;case'player-queue':collapsePlayer(false);navigate('queue');break;case'show-history':navigate('history');break;case'edit-library':editing=!editing;joining=null;renderLibrary();break;case'arrange-groups':containingSettingsScroll=$('#settings').scrollTop;groupMode=true;renderSettings();$('#settings').scrollTop=settingsScrolls.get('groups')||0;$('#settingsBack').focus({preventScroll:true});break;case'start-group':joining=fId;renderLibrary();break;case'cancel-group':joining=null;renderLibrary();break;case'join':if(joining&&joining!==fId){state.groups=blocks().map(g=>g.filter(id=>id!==joining)).filter(g=>g.length);let group=state.groups.find(g=>g.includes(fId));group.splice(group.indexOf(fId)+1,0,joining);joining=null;await persist();renderLibrary();}break;case'ungroup':{const groups=blocks(),index=groups.findIndex(g=>g.includes(fId));state.groups=groups.map(g=>g.filter(id=>id!==fId)).filter(g=>g.length);state.groups.splice(index,0,[fId]);scheduleSave();renderLibrary();break;}case'feed-up':case'feed-down':{const groups=blocks(),g=groups.find(g=>g.includes(fId)),i=g.indexOf(fId),delta=a==='feed-up'?-1:1;if(g.length>1&&i+delta>=0&&i+delta<g.length)[g[i],g[i+delta]]=[g[i+delta],g[i]];else{const index=groups.indexOf(g),next=index+delta;if(next>=0&&next<groups.length)[groups[index],groups[next]]=[groups[next],groups[index]];}state.groups=groups;scheduleSave();renderLibrary();break;}case'unsubscribe':{const f=podcast(fId);const snapshot=structuredClone(state);const ids=state.episodes.filter(e=>e.feedId===fId).map(e=>e.id);
 const hasAudio=ids.filter(id=>offline.has(id)).length;
 if(hasAudio&&!confirm((sv()?`Avsluta prenumerationen på ${f.title}?`:`Unsubscribe from ${f.title}?`)+' '+deletionMessage(hasAudio)))break;
 settings(false);
 if(ids.includes(state.current)){
  ++loadGeneration;audio.pause();audio.removeAttribute('src');playerError='';pendingStart=false;state.sleepStoppedAtEnd=null;sleepEnd=false;sleep=0;returnPoint=null;state.current=null;
  if(objectUrl)URL.revokeObjectURL(objectUrl);objectUrl='';collapsePlayer(false);
 }
 for(const x of ids)await removeAudio(x);
 state.feeds=state.feeds.filter(f=>f.id!==fId);state.episodes=state.episodes.filter(e=>e.feedId!==fId);state.queue=state.queue.filter(id=>!ids.includes(id));state.groups=state.groups.map(g=>g.filter(id=>id!==fId)).filter(g=>g.length);await persist();navigate('library');if(!hasAudio)notice(sv()?`Prenumerationen på ${f.title} har avslutats`:`Unsubscribed from ${f.title}`,()=>{if(!podcast(f.id)){state.feeds.splice(Math.min(snapshot.feeds.findIndex(x=>x.id===f.id),state.feeds.length),0,f);const restored=snapshot.episodes.filter(e=>e.feedId===f.id);state.episodes.push(...restored);state.groups=state.groups.map(g=>g.filter(id=>id!==f.id));const original=snapshot.groups.find(g=>g.includes(f.id));if(original){let group=state.groups.find(g=>g.some(id=>original.includes(id)));if(group)group.splice(Math.min(original.indexOf(f.id),group.length),0,f.id);else state.groups.push([f.id]);}state.queue.push(...snapshot.queue.filter(id=>restored.some(e=>e.id===id)&&!state.queue.includes(id)));}persist();render();});break;}}}catch(err){notice(err.message);}});
$('#export').onclick=()=>{recordPosition();const blob=new Blob([JSON.stringify(state,null,2)],{type:'application/json'}),url=URL.createObjectURL(blob),a=document.createElement('a');a.href=url;a.download='buds-browser-backup-'+new Date().toISOString().slice(0,10)+'.json';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);};
$('#import').onchange=async event=>{const file=event.target.files[0];if(!file)return;const status=$('#importStatus');try{if(file.size>50*1024*1024)throw Error('Import exceeds 50 MB.');const raw=await file.text();if(raw.trim().startsWith('{')){const imported=validateBackup(JSON.parse(raw));if(!confirm(sv()?`Ersätt biblioteket med ${imported.feeds.length} poddar från säkerhetskopian? Exportera ditt nuvarande bibliotek först vid behov.`:`Replace this browser library with ${imported.feeds.length} podcasts from the backup? Export your current library first if needed.`)){status.textContent=ui('Import cancelled.');return;}audio.pause();audio.removeAttribute('src');loading=false;++loadGeneration;
 for(const job of downloads.values())job.ctrl.abort();
 sleep=0;sleepEnd=false;returnPoint=null;pendingStart=false;timerStoppedEpisode=null;playerError='';settingsTarget=null;state=imported;selections.clear();for(const [id,ids] of Object.entries(state.selections||{}))selections.set(id,new Set(ids));await persist();collapsePlayer(false);$('#feedUrl').value=state.draft||'';navigate('library');applyLanguage();renderSettings();if(selected())await loadEpisode(selected(),false);status.textContent=ui('Library restored. Offline audio is not part of backups.');}else{const doc=new DOMParser().parseFromString(raw,'text/xml');if(doc.querySelector('parsererror')||doc.documentElement.localName!=='opml')throw Error('Choose a Buds JSON backup or OPML subscription list.');const urls=[...new Set([...doc.querySelectorAll('outline[xmlUrl]')].map(e=>webUrl(e.getAttribute('xmlUrl'))).filter(Boolean))];if(!urls.length)throw Error('No feed URLs found in OPML.');let ok=0,bad=0;status.textContent=ui('Importing subscriptions…');for(const url of urls.slice(0,200)){if(state.feeds.some(f=>f.url===url)){ok++;continue;}try{const parsed=await fetchFeed(url),f={id:crypto.randomUUID(),url,title:parsed.title,description:parsed.description,artwork:parsed.artwork,overrides:{},hidePlayed:true,refreshedAt:Date.now()};state.feeds.push(f);merge(state,f,parsed.episodes);ok++;}catch(e){state.feeds.push({id:crypto.randomUUID(),url,title:new URL(url).hostname,description:'',overrides:{},hidePlayed:true,error:networkFailure(e),refreshAttemptedAt:Date.now()});bad++;}await persist();}render();status.textContent=sv()?`Importerade ${ok} flöden. ${bad} behöver ett nytt försök eller en XML-fil.${urls.length>200?' Bara de första 200 behandlades.':''}`:`Imported ${ok} feeds; ${bad} need retry or XML import.${urls.length>200?' Only the first 200 were processed.':''}`;}}catch(e){status.textContent=ui(e.message);}finally{event.target.value='';}};
document.addEventListener('keydown',e=>{if($('#orderDialog').open)return;if(e.key==='Tab'&&!$('#settings').hidden){
  const controls=Array.from(document.querySelectorAll('#settings button,#settings input,#settings select,#settings summary,#settings a')).filter(el=>!el.disabled&&el.getClientRects().length);
  const index=controls.indexOf(document.activeElement);
  if(e.shiftKey&&index<=0){e.preventDefault();controls.at(-1)?.focus();}else if(!e.shiftKey&&(index<0||index===controls.length-1)){e.preventDefault();controls[0]?.focus();}
}if(e.key==='Escape'){const menu=Array.from(document.querySelectorAll('.episodeMenu[open],.bulkMenu[open],#playerMenu[open],.timerMenu[open],.coverMenu[open],.groupActions[open],.speedMenu[open]')).at(-1);if(menu){menu.open=false;menu.querySelector('summary')?.focus();}else if(!$('#settings').hidden&&joining){joining=null;renderSettings();}else if(!$('#settings').hidden&&groupMode){$('#settingsBack').click();}else if(!$('#settings').hidden)settings(false);else if(expanded)collapsePlayer();else if(joining){joining=null;renderLibrary();}else if(selection().size){selections.set(feedId,new Set());scheduleSave();render();}else if(state.addOpen){state.addOpen=false;render();}else if(view!=='library')navigate('library');}});
document.addEventListener('visibilitychange',()=>{if(document.visibilityState==='hidden'){recordPosition();persist().catch(()=>{});}else if(navigator.onLine)refreshStale();});
function refreshStale(){for(const f of state.feeds)if(refreshDue(f))refresh(f.id);}
window.addEventListener('pagehide',()=>{recordPosition();persist().catch(()=>{});});
$('#barBeans').innerHTML=beans();$('#back').innerHTML=glyph('back');$('#settingsToggle').innerHTML=glyph('settings');$('#settingsClose').innerHTML=glyph('settings');$('#fullToggle').innerHTML=glyph('full')+'<span>Fullscreen</span>';$('#settingsBack').onclick=()=>{settingsScrolls.set('groups',$('#settings').scrollTop);groupMode=false;joining=null;renderSettings();$('#settings').scrollTop=containingSettingsScroll;$('[data-action="arrange-groups"]')?.focus({preventScroll:true});};
applyLanguage();render();if(selected())await loadEpisode(selected(),false);setInterval(()=>{if(document.visibilityState==='visible'&&navigator.onLine)refreshStale();},5*60*1000);refreshStale();
if('serviceWorker'in navigator)navigator.serviceWorker.register('./sw.js',{scope:'./'}).catch(()=>notice('Offline page caching is unavailable. Audio and library remain saved locally.'));

function markEpisode(e){
 if(e)markBatch([e.id],!e.played,false);
}
function markBatch(ids,played,bulk){
 const drops=played?ids.filter(id=>offline.has(id)&&effective(state,podcast(find(id)?.feedId),'deleteFinished')):[];
 if(bulk&&drops.length&&!confirm(ui('Mark played?')+' '+deletionMessage(drops.length)))return false;
 const previous=new Map(),library=state;
 for(const id of ids){
  const ep=find(id);
  if(!ep||Boolean(ep.played)===played&&(played||!ep.position))continue;
  previous.set(id,{played:ep.played,position:ep.position,lastPlayed:ep.lastPlayed,retryDownload:ep.retryDownload});
   ep.retryDownload=false;
   if(downloads.has(id))downloads.get(id).replay=false;
  if(state.current===id){
   pendingStart=false;
   state.sleepStoppedAtEnd=null;
   timerStoppedEpisode=null;
   audio.pause();
   if(!played&&audio.readyState)audio.currentTime=0;
  }
  ep.played=played;ep.lastPlayed=Date.now();
  if(!played)ep.position=0;
 }
 const saved=persist();
 saved.catch(()=>{});
 render();renderPlayer();
 if(drops.length&&bulk){
  saved.then(()=>{if(state===library)return deleteFinished(drops);}).catch(()=>{});
 }else if(previous.size){
  let undone=false;
  notice(ui(played?'Marked played':'Marked unplayed')+(bulk?' · '+previous.size:''),()=>{
   if(library!==state)return;
   undone=true;
   for(const [id,old] of previous){
    const ep=find(id);
    if(ep?.played===played)Object.assign(ep,old);
   }
   persist().catch(()=>{});render();renderPlayer();
  });
  if(drops.length)setTimeout(async()=>{
   try{await saved;}catch{return;}
   if(!undone&&library===state)await deleteFinished(drops);
  },7000);
 }
 return true;
}
function setSpeed(value,player=false){
 if(value!==null)value=Math.max(.5,Math.min(3,Math.round(value*20)/20));
 if(!player){editPreference('speed',value);return;}
 currentFeed().overrides.speed=value;
 audio.playbackRate=effective(state,currentFeed(),'speed');
 persist().catch(()=>{});renderPlayer();
}
document.addEventListener('click',async event=>{
 const b=event.target.closest('[data-action]');if(!b)return;const a=b.dataset.action,el=b.closest('[data-id]'),id=el?.dataset.id,e=find(id),fId=b.closest('[data-feed]')?.dataset.feed;
 if(a==='select'||a==='select-above'||a==='select-below'){event.preventDefault();const ids=new Set(selection());if(a==='select'){ids.has(id)?ids.delete(id):ids.add(id);}else{const items=visibleEpisodes(podcast(feedId)),i=items.findIndex(e=>e.id===id);for(const ep of (a==='select-above'?items.slice(0,i+1):items.slice(i)))ids.add(ep.id);}selections.set(feedId,ids);scheduleSave();render();}
 if(a==='select-all'){const episodes=visibleEpisodes(podcast(feedId)),allSelected=episodes.length>0&&episodes.every(e=>selection().has(e.id));selections.set(feedId,allSelected?new Set():new Set([...selection(),...episodes.map(e=>e.id)]));scheduleSave();render();}
 if(a==='filter'){const f=podcast(feedId);f.hidePlayed=!f.hidePlayed;scheduleSave();render();}
 if(a.startsWith('bulk-')){
  const target=feedId,ids=[...selection()].filter(id=>find(id)?.feedId===target);
  if(a==='bulk-played'||a==='bulk-unplayed'){
   if(!markBatch(ids,a==='bulk-played',true))return;
  }else if(a==='bulk-delete'){
   const n=ids.filter(id=>offline.has(id)).length;
   if(n&&!confirm(sv()?`Ta bort ${n} hämtningar?`:`Delete ${n} ${n===1?'download':'downloads'}?`))return;
   try{for(const id of ids)await removeAudio(id);}catch(err){notice(err.message);render();return;}
  }else if(a==='bulk-download')for(const id of ids)download(id);
  selections.set(target,new Set());persist().catch(()=>{});render();renderPlayer();
 }
 if(a==='slower'||a==='faster'){const player=!!b.closest('#expandedPlayer'),f=podcast(player?selected()?.feedId:settingsTarget);setSpeed(effective(state,f,'speed')+(a==='faster'?.05:-.05),player);}
 if(a==='player-reset-speed'){setSpeed(null,true);$('#playerSpeed')?.focus({preventScroll:true});}
 if(a.startsWith('reset-')){
  const key=a.slice(6);editPreference(key,null);
  document.getElementById(key==='speed'?'settingsSpeed':key)?.focus({preventScroll:true});
 }
 if(a==='pick-output'||a==='retry-output')await chooseOutput();
 if(a==='default-output')await chooseOutput('');
 if(a==='copy-feed'){
  const label=b.querySelector('span');
  try{
   await navigator.clipboard.writeText(podcast(fId).url);
   label.textContent=ui('Copied');setTimeout(()=>label.textContent=ui('Feed URL'),1800);
  }catch{label.textContent=ui('Select the address to copy');}
 }
 if(a==='mark-all-played'||a==='mark-all-unplayed'){
  markBatch(state.episodes.filter(e=>e.feedId===settingsTarget).map(e=>e.id),a==='mark-all-played',true);
 }
 if(a==='return-seek'||a==='dismiss-return'){
  if(a==='return-seek'&&returnPoint?.id===state.current){seekTo(returnPoint.position);}
  returnPoint=null;renderPlayer();syncPlayer();$('#seek').focus();
 }
 if(['timer-set','timer-end','timer-add','timer-off'].includes(a)){
   sleepEnd=a==='timer-end';
   sleep=a==='timer-set'?Number(b.dataset.minutes)*60:a==='timer-add'?sleep+300:0;
   if(lastTick!==null)lastTick=performance.now();
   $('.timerMenu').open=false;
   renderMini();renderPlayer();
   $('.timerMenu summary').focus({preventScroll:true});
 }
 if(a==='finish-sleep'){
   if(b.dataset.choice===JSON.stringify(sleepFinish(state,offline)))await finishEpisode(selected());
   else renderPlayer();
 }
 if(a==='cover-up'||a==='cover-down'){const i=state.feeds.findIndex(f=>f.id===fId),j=i+(a==='cover-up'?-1:1);if(j>=0&&j<state.feeds.length)[state.feeds[i],state.feeds[j]]=[state.feeds[j],state.feeds[i]];scheduleSave();renderLibrary();}
 if(['show-queue','show-history'].includes(a)){settings(false);if(expanded)collapsePlayer(false);}if(a==='recover-feed')settings(false);
 const menu=b.closest('.episodeMenu,#playerMenu,.bulkMenu,.coverMenu,.groupActions');if(menu&&!b.closest('.browserActions,.audioOutput'))menu.open=false;
});
document.addEventListener('click',event=>{if(!event.target.isConnected)return;for(const menu of document.querySelectorAll('.episodeMenu[open],.bulkMenu[open],#playerMenu[open],.timerMenu[open],.coverMenu[open],.groupActions[open],.speedMenu[open]'))if(!menu.contains(event.target))menu.open=false;});
// Cover order is independent of playback group order, as in the Android library.
let dragged=null,hold=null,startPoint=null,suppressClick=false;
function moveCover(source,target){const i=state.feeds.findIndex(f=>f.id===source),j=state.feeds.findIndex(f=>f.id===target);if(i<0||j<0||i===j)return;const [f]=state.feeds.splice(i,1);state.feeds.splice(j,0,f);scheduleSave();renderLibrary();}
document.addEventListener('dragstart',event=>{const item=event.target.closest('[data-feed]');if(!item)return;dragged=item.dataset.feed;event.dataTransfer.effectAllowed='move';event.dataTransfer.setData('text/plain',dragged);});
document.addEventListener('dragover',event=>{const item=event.target.closest('[data-feed],.playbackBlock,.playbackGap');if(item){event.preventDefault();item.classList.add('dropTarget');}});
document.addEventListener('dragleave',event=>event.target.closest('.dropTarget')?.classList.remove('dropTarget'));
function groupOutside(source,before){const original=blocks(),target=original.find(g=>g[0]===before)?.find(id=>id!==source),groups=original.map(g=>g.filter(id=>id!==source)).filter(g=>g.length),index=target?groups.findIndex(g=>g.includes(target)):groups.length;groups.splice(index<0?groups.length:index,0,[source]);state.groups=groups;scheduleSave();renderSettings();}
function groupDrop(source,target,y){if(source===target)return;const groups=blocks().map(g=>g.filter(id=>id!==source)).filter(g=>g.length),group=groups.find(g=>g.includes(target));if(!group){groups.push([source]);}else if(y<.22)group.splice(group.indexOf(target),0,source);else if(y>.78)group.splice(group.indexOf(target)+1,0,source);else group.splice(group.indexOf(target)+1,0,source);state.groups=groups;scheduleSave();renderSettings();}
document.addEventListener('drop',event=>{event.preventDefault();const item=event.target.closest('[data-feed]'),gap=event.target.closest('.playbackGap');if(!dragged)return;if(groupMode){if(gap)groupOutside(dragged,gap.dataset.before);else if(item){const r=item.getBoundingClientRect();groupDrop(dragged,item.dataset.feed,(event.clientY-r.top)/r.height);}else groupDrop(dragged,null,0);}else if(item)moveCover(dragged,item.dataset.feed);dragged=null;document.querySelectorAll('.dropTarget').forEach(e=>e.classList.remove('dropTarget'));});
document.addEventListener('pointerdown',event=>{if(event.pointerType==='mouse')return;const item=event.target.closest('.tile,.groupRow');if(item&&!event.target.closest('button:not(.coverButton)')){startPoint={x:event.clientX,y:event.clientY,id:item.dataset.feed};hold=setTimeout(()=>{dragged=startPoint?.id;item.classList.add('source');suppressClick=true;},500);}});
document.addEventListener('pointermove',event=>{if(!startPoint)return;if(!dragged&&Math.hypot(event.clientX-startPoint.x,event.clientY-startPoint.y)>10){clearTimeout(hold);startPoint=null;}else if(dragged){event.preventDefault();document.querySelectorAll('.dropTarget').forEach(e=>e.classList.remove('dropTarget'));document.elementFromPoint(event.clientX,event.clientY)?.closest('[data-feed]')?.classList.add('dropTarget');}},{passive:false});
document.addEventListener('pointerup',event=>{clearTimeout(hold);if(dragged&&event.pointerType!=='mouse'){const hit=document.elementFromPoint(event.clientX,event.clientY),item=hit?.closest('[data-feed]'),gap=hit?.closest('.playbackGap');if(groupMode&&gap)groupOutside(dragged,gap.dataset.before);else if(item){if(groupMode){const r=item.getBoundingClientRect();groupDrop(dragged,item.dataset.feed,(event.clientY-r.top)/r.height);}else moveCover(dragged,item.dataset.feed);}dragged=null;document.querySelectorAll('.source,.dropTarget').forEach(e=>e.classList.remove('source','dropTarget'));}startPoint=null;});
document.addEventListener('pointerdown',()=>{suppressClick=false;},true);
document.addEventListener('click',event=>{if(suppressClick){suppressClick=false;if(event.detail!==0){event.stopImmediatePropagation();event.preventDefault();}}},true);
document.addEventListener('pointercancel',event=>{if(event.pointerType==='mouse')return;clearTimeout(hold);dragged=null;startPoint=null;suppressClick=false;});
document.addEventListener('dragend',()=>{dragged=null;document.querySelectorAll('.source,.dropTarget').forEach(e=>e.classList.remove('source','dropTarget'));});
// A horizontal swipe acts on its episode; vertical movement remains scrolling.
let swipe=null;
document.addEventListener('pointerdown',event=>{const row=event.target.closest('.episode');if(row&&!event.target.closest('button,.episodeMenu,input')&&!selection().size)swipe={id:row.dataset.id,x:event.clientX,y:event.clientY,width:row.clientWidth};});
document.addEventListener('pointerup',event=>{if(swipe&&event.clientX-swipe.x < -swipe.width*.32&&Math.abs(event.clientY-swipe.y)<60){suppressClick=true;markEpisode(find(swipe.id));}swipe=null;});
let pull=null;
document.addEventListener('pointerdown',event=>{if((event.target.closest('header,#expandedPlayer .playerTop')||(!expanded&&event.target.closest('main')&&window.scrollY===0)||(expanded&&event.target.closest('.playerContent')?.scrollTop===0))&&!event.target.closest('button,summary,input'))pull={y:event.clientY,x:event.clientX,player:expanded};});
document.addEventListener('pointerup',event=>{if(pull&&event.clientY-pull.y>140&&Math.abs(event.clientX-pull.x)<50){suppressClick=true;if(pull.player)collapsePlayer();else if(view==='feed')refresh(feedId);else Promise.all(state.feeds.map(f=>refresh(f.id)));}pull=null;});

document.addEventListener('click',event=>{const content=event.target.closest('.playerNotes[open] p,.feedDescription[open] p,.notes[open] .description,.notes[open]>.time');if(content)content.closest('details').open=false;});

document.addEventListener('touchmove',event=>{if(dragged)event.preventDefault();},{passive:false});

let toolHold=null,toolOrigin=null;
document.addEventListener('pointerdown',event=>{const target=event.target.closest('.tool[aria-label]');if(!target||event.pointerType==='mouse')return;toolOrigin={x:event.clientX,y:event.clientY};toolHold=setTimeout(()=>{notice(target.getAttribute('aria-label'));suppressClick=true;},650);});
document.addEventListener('pointermove',event=>{if(toolOrigin&&Math.hypot(event.clientX-toolOrigin.x,event.clientY-toolOrigin.y)>10){clearTimeout(toolHold);toolOrigin=null;}});
for(const name of ['pointerup','pointercancel'])document.addEventListener(name,()=>{clearTimeout(toolHold);toolOrigin=null;});

// Native menu items dismiss before the operation; speed adjustments deliberately stay open.
document.addEventListener('click',event=>{const action=event.target.closest('[data-action]');if(!action||action.closest('.browserActions,.audioOutput'))return;const menu=action.closest('.episodeMenu,#playerMenu,.bulkMenu,.coverMenu,.groupActions');if(menu)menu.open=false;},true);

// Like native DropdownMenu, keep contextual actions attached to their trigger and inside the viewport.
const menuSelector='.episodeMenu[open],.bulkMenu[open],#playerMenu[open],.timerMenu[open],.coverMenu[open],.groupActions[open]';
let menuFrame=0;
function positionMenus(){
  menuFrame=0;
  const viewport=window.visualViewport,left=viewport?.offsetLeft||0,top=viewport?.offsetTop||0,width=viewport?.width||innerWidth,height=viewport?.height||innerHeight;
  for(const menu of document.querySelectorAll(menuSelector)){
    const popup=menu.querySelector(':scope>.actions'),anchor=menu.querySelector(':scope>summary');if(!popup||!anchor)continue;
    popup.classList.add('viewportMenu');popup.style.maxHeight=Math.max(48,height-16)+'px';
    const box=anchor.getBoundingClientRect(),size=popup.getBoundingClientRect(),below=top+height-box.bottom-8,above=box.top-top-8;
    popup.style.left=Math.max(left+8,Math.min(box.right-size.width,left+width-size.width-8))+'px';
    popup.style.top=Math.max(top+8,Math.min(below<size.height&&above>below?box.top-size.height:box.bottom,top+height-size.height-8))+'px';
  }
}
function scheduleMenus(){if(!menuFrame)menuFrame=requestAnimationFrame(positionMenus);}
document.addEventListener('toggle',scheduleMenus,true);
window.addEventListener('scroll',scheduleMenus,true);
window.addEventListener('resize',scheduleMenus);
window.visualViewport?.addEventListener('resize',scheduleMenus);
window.visualViewport?.addEventListener('scroll',scheduleMenus);
