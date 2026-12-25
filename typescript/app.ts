'use strict';
const native: NativeBridge =window.AnipekNative, $=id=>document.getElementById(id);
const esc=s=>String(s==null?'':s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const paths={Home:'M3 10 12 3 21 10V21H15V14H9V21H3Z',Browse:'M3 3H10V10H3ZM14 3H21V10H14ZM3 14H10V21H3ZM14 14H21V21H14Z',Schedule:'M3 6H21V21H3ZM7 3V8M17 3V8M3 11H21M8 15H10M14 15H16','My List':'M5 3H19V21L12 16 5 21Z',Profile:'M7 8A5 5 0 1 0 17 8A5 5 0 1 0 7 8M3 22A9 7 0 0 1 21 22',search:'M3 10A7 7 0 1 0 17 10A7 7 0 1 0 3 10M15 15L21 21',back:'M15 5L8 12 15 19',play:'M6 3L21 12 6 21Z',plus:'M12 4V20M4 12H20',check:'M4 12L9 17 20 6'};
const icon=n=>'<svg viewBox="0 0 24 24" aria-hidden="true"><path d="'+paths[n]+'" fill="'+(n==='play'?'currentColor':'none')+'"/></svg>';
paths.Browse=paths.search;
paths.tune='M3 7H13M17 7H21M3 17H7M11 17H21M13 5H17V9H13ZM7 15H11V19H7Z';
paths.gear='M12 8A4 4 0 1 0 12 16A4 4 0 1 0 12 8M10 2H14L15 5L18 5L21 9L19 12L21 15L18 19L15 19L14 22H10L9 19H6L3 15L5 12L3 9L6 5H9Z';
const tabs=['Home','Browse','Schedule','My List','Downloads','Profile'];
let page='Home',hero=0,lib='Favourites',selected,episode=1,previous='Home',query='',filters={},results=[],day=0,dates=[],seq=0,searchId=0,searchPage=1,more=false,loading=false,notice='',homeMsg='',pendingPick,toastTimer;
let featured,ranked=[],latest,fields,progress={},catalog=new Map(),calls=new Map(),scheduleCache={};
const user=native.uid?.()||'',storeKey=user?'account_'+user:'anipek';
const data=JSON.parse(localStorage[storeKey]||'{"name":"Guest","saved":[],"sources":{},"recent":{},"titles":{}}');
if(user&&!localStorage[storeKey])data.name=(native.email().split('@')[0]||'Viewer').slice(0,30);
function save(){
 const json=JSON.stringify(data);
 try{localStorage[storeKey]=json}catch(e){
  for(const k of ['pagecache1','pagecache2','pagecache3','carousel16','ranked','latest','upcoming'])localStorage.removeItem(k);
  localStorage[storeKey]=json;
 }
}
function readLibrary(){
 progress=JSON.parse(native.drainProgress());
 if(native.favourites)data.saved=JSON.parse(native.favourites(JSON.stringify(data.saved)));
 for(const [k,p] of Object.entries(progress)){
  const id=k.split(':')[0];
  if(!catalog.has(id)&&p.series)register([{id,name:p.series}]);
 }
 for(const id of data.saved)if(!catalog.has(id))register([{id,name:id.replace(/-/g,' ')}]);
}
function toast(s){$('toast').textContent=s;$('toast').className='show';clearTimeout(toastTimer);toastTimer=setTimeout(()=>$('toast').className='',2800)}
function ask(kind,args){
 return new Promise((resolve,reject)=>{
  const token=String(++seq);
  calls.set(token,{resolve,reject});
  native.catalogue(token,kind,JSON.stringify(args));
 });
}
function register(rows){
 return rows.map(t=>{
  const old=catalog.get(t.id)||{};
  const entry=Object.assign({},old,t);
  if(old.img && old.img!==entry.img && !t.cachedImg)delete entry.cachedImg;
  if(old.banner && old.banner!==entry.banner)delete entry.cachedBanner;
  catalog.set(t.id,entry);return entry;
 });
}
function key(t: AnimeTitle,ep: number): string{return t.id+':'+ep}
function media(t,ep){return (t.sources||[]).concat(data.sources[key(t,ep)]||[])}
function remember(t: AnimeTitle): void{data.titles[t.id]=t;save()}
function historyRows(){
 const log={...progress};
 for(const [id,r] of Object.entries(data.recent)){
  const k=id+':'+r.ep;
  if(!log[k])log[k]={opened:true,at:r.at};
 }
 return Object.keys(log).sort((a,b)=>log[b].at-log[a].at).map(k=>{
  const [id,ep]=k.split(':');return {t:catalog.get(id),ep:Number(ep),p:log[k]};
 }).filter(r=>r.t);
}
function picture(t: AnimeTitle): string{return '<img loading="lazy" alt="" src="'+esc(t.cachedImg||t.img)+'">'}
function card(t,ep,p){
 const meta=t.duration?t.duration+'s · Short':[t.format,t.sub?'Sub':'',t.dub?'Dub':''].filter(Boolean).join(' · ');
 const count=Math.max(t.sub||0,t.dub||0);
 const cap=ep&&!t.duration?'EP '+ep:t.duration?'PLAY':count?'EP '+count:'';
 return '<button class="card" data-open="'+esc(t.id)+'" data-ep="'+(ep||1)+'"><div class="cover"><span class="initial">'+esc(t.name.slice(0,2))+'</span>'+picture(t)+(cap?'<span class="cap">'+cap+'</span>':'')+(p&&p.duration?'<div class="prog"><i style="width:'+Math.min(100,100*p.pos/(p.duration||1))+'%"></i></div>':'')+'</div><strong>'+esc(t.name)+'</strong><small>'+esc(p?(p.done?'Watched':p.opened?'Opened':p.embedded?'In player':'Resume')+(t.duration?'':' · Ep '+ep):meta||'Series')+'</small></button>';
}
function grid(items){return '<div class="grid">'+items.join('')+'</div>'}
function section(name,cards,action=''){
 return cards.length?'<section class="section"><div class="section-head"><h2>'+name+'</h2>'+action+'</div><div class="rail">'+cards.join('')+'</div></section>':'';
}
function btn(action,label,cls='ghost'){return '<button class="'+cls+'" data-act="'+action+'">'+label+'</button>'}
function chip(action,label,active){return btn(action,esc(label),'chip'+(active?' active':''))}
function savedButton(t: AnimeTitle): string{
 const yes=data.saved.includes(t.id);
 return '<button class="favToggle'+(yes?' saved':'')+'" data-act="save" aria-pressed="'+yes+'" aria-label="'+(yes?'Remove from favourites':'Add to favourites')+'"><span>'+(yes?'♥':'♡')+'</span><b>'+(yes?'Favourited':'Favourite')+'</b></button>';
}
function header(){
 if(['Home','Browse','Profile'].includes(page))return '';
 if(page==='Detail')return '<header class="backbar">'+btn('back',icon('back'),'icon')+'</header>';
 return '<header><button class="wordmark" data-act="Home"><img class="identity" src="art/anetivi.webp" alt="AneTIVI"></button><div class="actions"><button aria-label="Search" class="icon" data-act="search">'+icon('search')+'</button><button aria-label="My list" class="icon" data-act="My List">'+icon('My List')+'</button></div></header>';
}
function firstEpisode(t){
 const recent=historyRows().find(row=>row.t.id===t.id&&!row.p.done);
 return recent?recent.ep:1;
}
const libraryPages=[],knownIds=new Set(),pageKeys=new Set(),positions={};
let pageNum=0,fetching=false,lastPage=false,failedFeed=false,observer,searchRetry=false,activeMood='';
const moods=[['😄','Happy','Comedy'],['🔥','Excited','Action'],['🥹','Emotional','Drama'],['😍','Romantic','Romance'],['😱','Scared','Horror'],['🕵️','Curious','Mystery'],['🌙','Dreamy','Fantasy'],['🌿','Relaxed','Slice of Life']];
function moodPicker(){
 showSheet('How do you feel?', '<div class="moods">'+moods.map(([emo,title],i)=>btn('mood:'+i,'<b>'+emo+'</b>'+title,'mood')).join('')+'</div>');
}
function stash(){
 if(!['Home','Browse','My List','Profile'].includes(page)||!document.querySelectorAll)return;
 positions[page]={y:window.scrollY,x:Array.from(document.querySelectorAll('.rail')).map(r=>r.scrollLeft)};
}
function restore(){
 const scroll=positions[page];if(!scroll||!document.querySelectorAll)return;
 document.querySelectorAll('.rail').forEach((r,i)=>r.scrollLeft=scroll.x[i]||0);
 window.scrollTo(0,scroll.y);
}
function groupPage(items,n){
 const left=items.slice(),groups=[],used=new Set();
 while(left.length){
  const genres=new Map();
  for(const x of left)for(const g of (x.genre||'').split(' · '))if(g&&!used.has(g))genres.set(g,(genres.get(g)||0)+1);
  const [g,num]=Array.from(genres).sort((a,b)=>b[1]-a[1])[0]||[];
  let label,chunk;
  if(num>=5&&left.length>8){
   used.add(g);label=g;
   chunk=left.filter(t=>t.genre.split(' · ').includes(g)).slice(0,10);
   for(const item of chunk)left.splice(left.indexOf(item),1);
  }else{
   chunk=left.splice(0,left.length>12?9:12);label=n===1&&!groups.length?'Recommendations':'More to explore';
  }
  if(chunk.length<3&&groups.length)groups[groups.length-1].items.push(...chunk);
  else groups.push({label,items:chunk});
 }
 return groups;
}
function groupHTML(group,i){
 return section(esc(group.label),group.items.map(t=>card(t)),btn('collection:'+i,'See all  ›','smallbtn'));
}
function footer(){
 if(failedFeed)return btn('retryfeed','Retry loading titles','ghost');
 if(lastPage)return '<span>End of catalogue</span>';
 return '<span class="pulse"></span> Loading more titles…';
}
function discovery(){
 return '<div id="discovery">'+libraryPages.map(groupHTML).join('')+'</div><div class="tail" id="nextpage">'+footer()+'</div>';
}
function observe(){
 if(typeof IntersectionObserver==='undefined')return;
 if(observer)observer.disconnect();
 const el=document.querySelector('#nextpage, #nextsearch');
 if(!el)return;
 observer=new IntersectionObserver(entries=>{
  if(!entries.some(e=>e.isIntersecting)||!el.isConnected||document.hidden)return;
  if(el.id==='nextpage'&&!failedFeed)loadPage();
  if(el.id==='nextsearch'&&page==='Browse'&&more&&!loading&&!searchRetry)search(true,true);
 },{rootMargin:'0px 0px 650px 0px'});
 observer.observe(el);
}
async function loadPage(){
 if(fetching||lastPage)return;
 fetching=true;failedFeed=false;
 const tail=document.getElementById('nextpage');if(tail)tail.innerHTML=footer();
 try{
  const number=pageNum+1;
  let feed;
  try{
   feed=await ask('search',{page:number,sort:'most-viewed'});
   if(number<=3&&feed.items?.length)try{localStorage['pagecache'+number]=JSON.stringify(feed)}catch(ignore){}
  }catch(error){
   if(number>3)throw error;
   feed=localStorage['pagecache'+number]?JSON.parse(localStorage['pagecache'+number]):{items:await fetch('catalogue'+number+'.json').then(r=>r.json()),next:true};
   const info=document.querySelector('.feedmsg');if(!info)toast('Showing saved catalogue');
  }
  if(!Array.isArray(feed.items)||!feed.items.length)throw Error('No response');
  const fingerprint=feed.items.map(x=>x.id).join(',');
  if(pageKeys.has(fingerprint))throw Error('Repeated page');
  pageKeys.add(fingerprint);
  const exclude=new Set([...featured,...latest,...ranked,...upcoming].map(x=>x.id));
  const added=[];
  for(const x of feed.items){
   if(!x.id||knownIds.has(x.id)||exclude.has(x.id))continue;
   knownIds.add(x.id);added.push(x);
  }
  const groups=groupPage(register(added),number);
  const start=libraryPages.length;
  libraryPages.push(...groups);pageNum=number;lastPage=!feed.next;
  const target=document.getElementById('discovery');
  if(target)target.insertAdjacentHTML('beforeend',groups.map((g,i)=>groupHTML(g,i+start)).join(''));
 }catch(e){failedFeed=true}
 finally{
  fetching=false;
  const node=document.getElementById('nextpage');
  if(node){node.innerHTML=footer();if(!lastPage&&!failedFeed)observe()}
 }
}
function coverMode(){
 const list=data.saved.map(id=>catalog.get(id)).filter(Boolean);
 if(!list.length)return toast('Save a show first to choose your cover');
 showSheet('Profile artwork',grid(list.map(x=>btn('cover:'+x.id,'<div class="cover">'+picture(x)+'</div><strong>'+esc(x.name)+'</strong>','card'))));
}

let upcoming=[],trendRows=[],shelf='',typeTimer,typing=false;
data.terms=data.terms||[];
function art(t){return '<img alt="" src="'+esc(t.cachedBanner||t.banner||t.cachedImg||t.img)+'" data-fallback="'+esc(t.cachedImg||t.img)+'">'}
function slides(){
 const t=featured[hero];
 return '<button class="feature" data-open="'+esc(t.id)+'" data-ep="'+firstEpisode(t)+'">'+art(t)+'<span class="caption"><b>'+esc(t.name)+'</b><small>'+esc([t.format,t.sub?'Sub':'',t.dub?'Dub':''].filter(Boolean).join('   ·   '))+'</small></span></button>'+
 savedButton(t)+'<div class="pager">'+featured.map((x,i)=>'<button aria-label="'+esc(x.name)+'" data-act="hero:'+i+'"><i class="'+(i===hero?'lit':'')+'"></i></button>').join('')+'</div>';
}
function slide(i: number){
 if(page!=='Home')return;
 hero=(i+featured.length)%featured.length;$('hero').innerHTML=slides();
}
function rail(name,list,action){return section(name,list.slice(0,12).map(x=>card(x)),action?btn(action,'See all  ›','smallbtn'):'')}
function suggestions(){
 const watched=historyRows().map(r=>r.t),saved=data.saved.map(id=>catalog.get(id)).filter(Boolean);
 const known=new Set([...watched,...saved].map(x=>x.id));
 const genres=t=>(t.genre||'').split(' · ').filter(Boolean);
 const likes=new Set([...watched.slice(0,12),...saved].flatMap(genres));
 const score=t=>genres(t).filter(g=>likes.has(g)).length;
 return [...new Map([...trendRows,...latest].filter(t=>!known.has(t.id)&&!featured.some(x=>x.id===t.id)).map(t=>[t.id,t])).values()].sort((a,b)=>score(b)-score(a));
}
function home(){
 const resume=historyRows().filter(r=>!r.p.done&&!r.p.opened);
 const recent=Object.keys(data.recent).filter(id=>catalog.has(id)).sort((a,b)=>data.recent[b].at-data.recent[a].at);
 trendRows=ranked.length?ranked:featured;
 return '<div class="stage"><div id="hero">'+slides()+'</div><div class="topline"><span class="emblem"><img src="art/anetivi.webp" alt="AneTIVI"></span>'+'<div class="toptools"><button aria-label="Choose your mood" data-act="moods"><svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="M8 14 Q12 19 16 14 M9 9h.1 M15 9h.1"/></svg></button><button aria-label="Schedule" data-act="Schedule">'+icon('Schedule')+'</button></div>'+'</div></div>'+
 (homeMsg?'<div class="feedmsg">'+esc(homeMsg)+(refreshing?'':btn('refresh','Retry','smallbtn'))+'</div>':'')+
 section('Continue watching',resume.map(r=>card(r.t,r.ep,r.p)),btn('history','See all  ›','smallbtn'))+
 (!resume.length?section('Latest episodes',latest.slice(0,10).map(t=>card(t,Math.max(t.sub,t.dub,1))),btn('shelf:Latest','See all  ›','smallbtn')):'')+
 rail('Upcoming',upcoming,'shelf:Upcoming')+
 rail('Recommendations',suggestions(),'shelf:Recommended')+
 rail('Trending Now',trendRows,'shelf:Trending')+
 (resume.length?section('Latest episodes',latest.slice(0,10).map(t=>card(t,Math.max(t.sub,t.dub,1))),btn('shelf:Latest','See all  ›','smallbtn')):'')+
 section('Recently opened',recent.map(id=>card(catalog.get(id),data.recent[id].ep)))+
 rail('Favourite shows',data.saved.map(id=>catalog.get(id)).filter(Boolean),'My List')+discovery();
}
function landing(){
 const top=ranked.length?ranked:featured;
 return (typing&&data.terms.length?'<div class="terms"><h2>Recent searches</h2>'+data.terms.map((x,i)=>'<div>'+btn('term:'+i,icon('search')+esc(x),'term')+btn('forget:'+i,'×','removeTerm')+'</div>').join('')+'</div>':'<div class="ask">What are you looking for?<small>Find your next anime by title, genre or season.</small></div>')+
 rail('Top Anime',top,'shelf:Trending')+rail('Latest episodes',latest,'shelf:Latest')+rail('Upcoming',upcoming,'shelf:Upcoming')+discovery();
}
function matches(){
 if(!query&&!Object.keys(filters).length&&!shelf)return landing();
 const rows=results.filter(t=>!filters.exclude_watchlist||!data.saved.includes(t.id));
 return '<div class="page hits">'+(shelf?'<h2>'+esc(shelf)+'</h2>':'')+(loading?'<div class="loader" role="status"><i></i>Searching</div>':'')+(notice?'<p class="notice">'+esc(notice)+'</p>':'')+grid(rows.map(t=>card(t)))+(!rows.length&&!loading?'<p class="muted">No matches. Try another title or filter.</p>':'')+(more?'<div id="nextsearch" class="tail">'+btn('more',searchRetry?'Retry':'Load more','ghost center')+'</div>':'')+'</div>';
}
function browse(){
 return '<div class="finder"><form id="searchform" class="searchbar">'+icon('search')+'<input type="search" id="query" placeholder="Search" autocomplete="off" enterkeyhint="search" value="'+esc(query)+'" aria-label="Search anime"><button type="button" aria-label="Filters" data-act="filters">'+icon('tune')+'</button></form>'+
 (Object.keys(filters).length||shelf?'<div class="switch">'+btn('clear','Clear ×','chip')+chip('sub','Sub',filters['language[]']==='sub')+chip('dub','Dub',filters['language[]']==='dub')+'</div>':'')+'</div><div id="hits">'+matches()+'</div>';
}
function syncResults(){if(page==='Browse'&&$('hits')){$('hits').innerHTML=matches();observe()}}
function storeTerm(){
 if(!query)return;
 data.terms=[query,...data.terms.filter(s=>s.toLowerCase()!==query.toLowerCase())].slice(0,6);save();
}
document.addEventListener('focusin',e=>{if(e.target.id==='query'){typing=true;if(!query&&!shelf)syncResults()}});
document.addEventListener('input',e=>{
 if(e.target.id!=='query')return;
 query=e.target.value.trim();shelf='';clearTimeout(typeTimer);searchId++;notice='';more=false;
 results=query?Array.from(catalog.values()).filter(t=>t.name.toLowerCase().includes(query.toLowerCase())).slice(0,9):[];
 loading=!!query;syncResults();
 if(query||Object.keys(filters).length)typeTimer=setTimeout(()=>{if(page==='Browse')search(false,true)},360);
});
async function search(append=false,live=false){
 clearTimeout(typeTimer);shelf='';searchRetry=false;
 if(!live&&!append)storeTerm();
 const beforeAppend=results.length; const ticket=++searchId;
 const n=append?searchPage+1:1;
 const local=Array.from(catalog.values()).filter(t=>t.name.toLowerCase().includes(query.toLowerCase())&&(t.sources||Object.keys(data.sources).some(k=>k.startsWith(t.id+':')&&data.sources[k].length)));
 if(!live&&!append)results=filters.local?local:Object.keys(filters).length?[]:local.filter(t=>t.duration);
 notice='';more=false;loading=!filters.local;if(append&&live){const next=document.querySelector('#nextsearch');if(next)next.innerHTML='Loading…'}else if(live)syncResults();else render();
 if(filters.local)return;
 try{
  const res=await ask('search',Object.assign({keyword:query,page:n},filters));
  if(ticket!==searchId)return;
  if(!append)results=Object.keys(filters).length?[]:local;const before=results.length;searchPage=n;results=Array.from(new Map(results.concat(register(res.items)).map(t=>[t.id,t])).values());
  more=!!res.next&&(!append||results.length>before);
 }catch(e){
  if(ticket!==searchId)return;
  if(append){more=searchRetry=true;loading=false;syncResults();return}
  notice='Live search unavailable. Showing saved matches.';
  if(!append)results=Array.from(catalog.values()).filter(t=>t.name.toLowerCase().includes(query.toLowerCase())&&(!filters['language[]']||t[filters['language[]']]>0));
 }
 loading=false;
 const gridNode=append&&page==='Browse'&&document.querySelector?.('#hits .grid');
 if(gridNode&&results.length>beforeAppend){
  gridNode.insertAdjacentHTML('beforeend',results.slice(beforeAppend).filter(t=>!filters.exclude_watchlist||!data.saved.includes(t.id)).map(t=>card(t)).join(''));
  const anchor=document.querySelector('#nextsearch');if(anchor&&!more)anchor.remove();else if(anchor)anchor.innerHTML=btn("more","Load more","ghost");
  observe();
 }else syncResults();
}
function showSheet(title,body){
 $('sheet').innerHTML='<div class="modal"><div class="section-head"><h2>'+title+'</h2>'+btn('close','Close','smallbtn')+'</div>'+body+'</div>';$('sheet').hidden=false;
}
function field(name,label,value='',type='text'){
 return '<label class="field">'+label+'<input name="'+name+'" type="'+type+'" value="'+esc(value)+'"></label>';
}
function select(name,label,options,value){
 return '<label class="field">'+label+'<select name="'+name+'">'+options.map(([v,l])=>'<option value="'+esc(v)+'" '+(value===v?'selected':'')+'>'+esc(l)+'</option>').join('')+'</select></label>';
}
function filterSheet(){
 const labels=['Genre','Season','Year','Type','Status','Language','Rating','Source','Sort by','Hide saved'];
 showSheet('Search filters','<form id="filterform"><div class="filtergrid">'+Object.keys(fields).map((k,i)=>select(k,labels[i],[['','Any']].concat(fields[k]),filters[k])).join('')+field('ep_min','Min episodes',filters.ep_min,'number')+field('ep_max','Max episodes',filters.ep_max,'number')+'</div><button class="primary">Apply filters</button></form>');
}
function reactions(t){
 const v=data.reactions?.[t.id]||{};
 return '<div class="review"><h3>Your rating</h3><div>'+[1,2,3,4,5].map(n=>btn('stars:'+n,'<span aria-label="'+n+' stars">'+(n<=v.stars?'★':'☆')+'</span>','star')).join('')+'</div></div>'+
 '<div class="review"><h3>How did it make you feel?</h3><div>'+moods.slice(0,5).map(([emoji,title],n)=>btn('feeling:'+n,'<b>'+emoji+'</b>'+title,'reaction'+(n===v.feeling?' on':''))).join('')+'</div><small>Only on this device</small></div>';
}
function details(){
 const t=selected,streams=media(t,episode),p=progress[key(t,episode)],total=Math.max(t.sub||0,t.dub||0,episode,(t.sub||t.dub)?0:t.total||0);
 const seasons=t.seasons||[],start=Math.floor((episode-1)/50)*50+1;
 const eps=Array.from({length:Math.min(50,total-start+1)},(_,i)=>i+start);
 const sources=data.sources[key(t,episode)]||[];
 const similar=Array.from(new Map([...ranked,...latest,...featured,...libraryPages.slice(-4).flatMap(g=>g.items)].filter(x=>x.id!==t.id).map(x=>[x.id,x])).values()).sort((a,b)=>Number(b.format===t.format)-Number(a.format===t.format)).slice(0,9);
 const waiting=!t.sub&&!t.dub&&upcoming.some(x=>x.id===t.id);
 const tags=[t.format,t.sub?'Sub · '+t.sub:'',t.dub?'Dub · '+t.dub:''].filter(Boolean);
 const banner=t.cachedBanner||t.banner||t.cachedImg||t.img;
 return '<div class="detail-cover"><img alt="" src="'+esc(banner)+'" data-fallback="'+esc(t.img)+'"><div class="detail-copy"><h1>'+esc(t.name)+'</h1><div class="facts">'+esc([t.premiere,t.status,waiting?'Upcoming':total+(total===1?' episode':' episodes')].filter(Boolean).join('   •   '))+'</div></div></div><div class="page"><div class="tags wrap">'+tags.map(v=>'<span class="tag">'+esc(v)+'</span>').join('')+'</div><div class="detail-actions">'+(waiting?btn('Schedule','Schedule','primary'):btn('play',icon('play')+(p&&p.pos&&!p.done?'Resume':'Play')+' ep '+episode,'primary'))+savedButton(t)+'</div>'+
 (t.genre?'<p class="genre">'+esc(t.genre)+'</p>':'')+(t.desc?'<p class="desc" id="syn">'+esc(t.desc)+'</p>'+(t.desc.length>135?btn('expand','View more','read'):''):'')+
 (seasons.length>1?'<h2>Seasons</h2><div class="switch">'+seasons.map(s=>chip('season:'+s.id,s.name,s.id===t.id)).join('')+'</div>':'')+
 (waiting?'<p>Upcoming release</p></div>':'<div class="ephead"><h2>Episodes</h2><span>'+episode+' / '+total+'</span></div><div class="episodes">'+eps.map(i=>btn('ep:'+i,'<img loading="lazy" alt="" src="'+esc(i%2?banner:t.cachedImg||t.img)+'" style="object-position:'+ (20+i*19%60)+'% 32%"><span>Episode '+i+icon('play')+'</span>','episode'+(i===episode?' chosen':''))).join('')+'</div><div class="buttons">'+(start>1?btn('range:'+(start-1),'Previous 50'):'')+(start+49<total?btn('range:'+(start+50),'Next 50'):'')+'</div></div>')+
 (waiting?'':'<div class="page">'+reactions(t)+'</div>')+section('More Like This',similar.map(x=>card(x)))+'<div class="page"><div class="box"><b>Video sources</b><p class="subline">Select a server in the player or add your own source.</p>'+
 sources.map((s,i)=>'<div class="plainrow">'+esc(s.version+' · '+s.server+' · '+s.quality)+btn('remove:'+i,'Remove','smallbtn')+'</div>').join('')+btn('attach','Add source','smallbtn')+'</div></div>';
}
async function openTitle(id: string,ep: number){
 clearTimeout(typeTimer);if(page!=='Detail'){stash();previous=page;}
 page='Detail';episode=ep||1;selected=catalog.get(id);render();window.scrollTo(0,0);
 if(native.preload&&!upcoming.some(x=>x.id===id)&&!selected.duration&&!media(selected,episode).length)native.preload(id,episode);
 if(selected.duration||selected.seasons)return;
 try{
  const detail=await ask('detail',{id});
  register(detail.seasons);
  const t=register([detail])[0];
  if(page==='Detail'&&selected.id===id){selected=t;render()}
 }catch(e){if(page==='Detail'&&selected.id===id)toast('Extra title details unavailable')}
}
function attach(){
 showSheet('Add a video','<form id="sourceform">'+select('version','Version',['Original','Sub','Dub'].map(s=>[s,s]))+field('server','Server or file label','')+field('quality','Quality label','Source default')+field('uri','Direct HTTPS video or HLS URL','','url')+'<div class="btnline"><button class="primary">Save stream</button>'+btn('file','Choose file')+'</div></form>');
}
function addSource(s){
 const k=key(selected,episode);
 if(!s.server)s.server=s.uri.startsWith('content:')?'Device':new URL(s.uri).hostname;
 if(!s.quality)s.quality='Source default';
 if(!data.sources[k])data.sources[k]=[];
 data.sources[k].push(s);remember(selected);$('sheet').hidden=true;render();toast('Video added');
}
function play(){
 const t=page==='Home'?featured[hero]:selected,ep=page==='Home'?firstEpisode(t):episode,k=key(t,ep),p=progress[k],sources=media(t,ep);
 if(!t.duration)data.recent[t.id]={ep,at:Date.now()};
 remember(t);
 const spec={title:t.name+(t.duration?'':' · Ep '+ep),sources,
   initial:Math.max(0,sources.findIndex(s=>s.quality==='720p')),
   captions:t.captions||{},resume:p&&!p.done?p.pos||0:0};
 if(!t.duration){spec.id=t.id;spec.episode=ep;spec.series=t.name;spec.count=Math.max(t.sub||0,t.dub||0,ep)}
 native.play(k,JSON.stringify(spec));
}
function library(){
 const cards=lib==='Favourites'?data.saved.map(id=>catalog.get(id)).filter(Boolean).map(t=>card(t)):historyRows().map(r=>card(r.t,r.ep,r.p));
 return '<div class="page personal"><div class="switch">'+['Favourites','History'].map(n=>chip('lib:'+n,n,n===lib)).join('')+'</div><h2>'+(lib==='History'?'Watch history':'Favourites')+'</h2>'+(cards.length?grid(cards):'<div class="empty"><h3>'+(lib==='History'?'No viewing history yet':'Your list is empty')+'</h3><p>'+(lib==='History'?'Play an episode to start your history.':'Tap the heart on a title or in the player to save it here.')+'</p>'+btn('Home','Explore titles')+'</div>')+'</div>';
}
function schedule(){
 const rows=scheduleCache[day];
 return '<div class="page"><h1 class="page-title">Schedule</h1><div class="subline">AniList · Local airing times</div><div class="days">'+dates.slice(0,7).map((d,i)=>btn('day:'+i,d.toLocaleDateString('en',{weekday:'short'})+'<b>'+d.getDate()+'</b>','day'+(i===day?' active':''))).join('')+'</div>'+
 (rows===false?btn('retry','Retry schedule'):!rows?'<p>Loading air times…</p>':!rows.length?'<p>No releases listed.</p>':rows.map((r,i)=>'<button class="listrow" data-act="show:'+i+'"><span class="badge">'+new Date(r.time*1000).toLocaleTimeString([], {hour:'2-digit',minute:'2-digit',hour12:false})+'</span>'+picture(r)+'<span class="grow"><strong>'+esc(r.name)+'</strong><small>Episode '+r.ep+'</small></span></button>').join(''))+'</div>';
}
async function loadDay(i){
 day=i;render();if(scheduleCache[i])return;
 try{scheduleCache[i]=(await ask('schedule',{from:dates[i].getTime()/1000,until:dates[i+1].getTime()/1000})).items}
 catch(e){scheduleCache[i]=false}
 if(page==='Schedule'&&day===i)render();
}
paths.Downloads='M12 3V15M7 10L12 15L17 10M4 15V20H20V15';
const brand='<svg viewBox="52 115 464 380" class="brandA" aria-hidden="true"><path fill-rule="evenodd" d="M136 408L265 160H345L415 312Q270 347 136 408Z M275 240L342 285L275 329Z M112 451L124 429L246 390L213 451Z M325 366L421 324L481 451L364 451Z M72 444Q266 357 496 296Q300 388 72 444Z"/></svg>';
function appearance(){if(document.documentElement)document.documentElement.dataset.theme=data.theme||'dark'}
function settings(){
 showSheet('Settings','<form id="prefs">'+field('name','Display name',data.name)+select('theme','Appearance',[['dark','Dark'],['light','Light']],data.theme||'dark')+select('quality','Preferred download quality',[360,480,720,1080].map(n=>[String(n),n+'p']),data.quality||'720')+'<p class="hint">Closest available video track. Direct files keep their original quality.</p><label class="alertOpt"><input type="checkbox" name="alerts" '+(native.alerts?.()?'checked':'')+'> Download notifications</label><button class="primary">Save settings</button></form>'+btn('about','Know your developer','devlink'));
}
function about(){
 showSheet('App details','<div class="developer">'+brand+'<dl><dt>App name</dt><dd>AneTIVI</dd><dt>Developing company</dt><dd>Xylon Media Corp Ltd</dd><dt>App version</dt><dd>1.1</dd><dt>Build number</dt><dd>17</dd></dl>'+btn('settings','Back to settings','ghost')+'</div>');
}
function disk(){return JSON.parse(native.downloads?.()||'{"items":[],"used":0,"bytes":0}')}
function amount(n){return n>=1e9?(n/1e9).toFixed(2)+' GB':(n/1e6).toFixed(1)+' MB'}
function downloads(){
 const d=disk(),size=(d.used||0)+(d.bytes||0);
 return '<div class="page offline"><h1 class="page-title">Downloads</h1><div class="box"><div class="plainrow">Phone storage '+btn('settings','Settings','smallbtn')+'</div><progress max="20000000000" value="'+size+'"></progress><small>'+amount(size)+' of 20 GB used</small></div>'+
 (d.title?'<h2>Downloading</h2><div class="box">'+esc(d.title)+'<div class="plainrow">'+amount(d.bytes)+btn('cancelDL','Cancel','smallbtn')+'</div></div>':d.message?'<p class="hint">'+esc(d.message)+'</p>':'')+
 (d.items.length?'<h2>Saved videos</h2>'+d.items.sort((a,b)=>b.at-a.at).map(v=>'<div class="dlrow">'+btn('offline:'+v.id,icon('play')+'<span>'+esc(v.title)+'<small>'+amount(v.size)+'</small></span>','dlplay')+btn('removeDL:'+v.id,'Remove','smallbtn')+'</div>').join(''):'<div class="empty"><h3>Watch offline</h3><p>Tap Download in the player for supported videos. Keep AneTIVI open until the download finishes.</p>'+btn('Browse','Find anime')+'</div>')+'</div>';
}
let downloading=false;
setInterval(()=>{if(page==='Downloads'&&!document.hidden&&$('sheet').hidden){const active=!!disk().title;if(active||downloading)render();downloading=active}},1500);
let syncStatus='Ready to sync',syncBusy=false,syncAgain=false,authBusy=false;
function cloudSync(){
 if(!user||!native.sync||user!==native.uid())return;
 if(syncBusy){syncAgain=true;return}
 const titles={};
 for(const id of data.saved){
  const t=catalog.get(id);if(t)titles[id]={name:t.name,img:t.img,format:t.format};
 }
 const payload=JSON.stringify({at:data.cloudAt||0,name:data.name,ids:data.saved,titles});
 if(payload.length>440000){syncStatus='Library exceeds cloud size limit';toast(syncStatus);return}
 syncBusy=true;syncStatus='Syncing…';
 if($('syncState'))$('syncState').textContent=syncStatus;
 native.sync(user,payload);
}
function dirty(){data.cloudAt=Date.now();save();cloudSync()}
function loginAction(method: string,email='',password=''){
 if(authBusy)return;
 authBusy=true;
 if($('authStatus'))$('authStatus').textContent='Connecting…';if($('syncState')&&method==='logout')$('syncState').textContent='Signing out…';
 native.authenticate(method,email,password);
}
function account(create=false){
 const lock=native.signedIn?.()?btn('lock','Lock app','devlink'):btn('signin','Enable device lock','devlink');
 if(user){
  showSheet('Your account','<div class="accountBox">'+brand+'<h3>'+esc(data.name)+'</h3><p>'+esc(native.email())+'</p><p id="syncState" class="hint">'+esc(syncStatus)+'</p>'+btn('sync','Sync now','primary')+btn('edit','Edit display name')+btn('logout','Sign out','devlink')+lock+'</div>');
  return;
 }
 showSheet(create?'Create account':'Sign in','<div class="accountBox">'+btn('google','<b>G</b> Continue with Google','googleAuth')+'<div class="or">or use email</div><form id="cloudAuth"><label class="field">Email<input required name="email" type="email" autocomplete="email" placeholder="you@example.com"></label><label class="field">Password<input required minlength="6" name="password" type="password" autocomplete="'+(create?'new':'current')+'-password" placeholder="At least 6 characters"></label><input type="hidden" name="action" value="'+(create?'signUp':'signInWithPassword')+'"><button class="primary">'+(create?'Create account':'Sign in')+'</button></form><p id="authStatus" role="status"></p><div class="pair">'+btn(create?'account':'register',create?'Back to sign in':'Create account','devlink')+btn('reset','Forgot password?','devlink')+'</div><p class="hint">Your profile, favourites and watch history sync with your account. Guest activity stays separate. Downloads stay on this phone.</p>'+lock+'</div>');
}
function profile(){
 const fav=data.saved.map(id=>catalog.get(id)).filter(Boolean),watched=historyRows();
 const t=fav.find(x=>x.id===data.cover)||fav[0]||watched[0]?.t||featured[1]||featured[0];
 const stat=(n,label,act)=>btn(act,'<b>'+n+'</b>'+label,'stat');
 return '<div class="portrait">'+art(t)+btn('settings',icon('gear'),'icon')+'</div><div class="identityCard">'+btn('chooseCover',picture(t),'face')+'<h1>'+esc(data.name)+'</h1><small>'+esc(user?native.email():'Guest profile')+'</small><div class="numbers">'+stat(fav.length,'Saved','My List')+stat(new Set(watched.map(x=>x.t.id)).size,'Shows','history')+stat(watched.filter(x=>x.p.done).length,'Finished','history')+'</div><div class="shortcuts">'+btn('Schedule',icon('Schedule')+' Schedule')+btn('history','History')+btn('local','Playable')+btn('Downloads',icon('Downloads')+' Downloads')+btn('account',user?'Account':'Sign in')+btn('settings','Settings')+'</div></div>'+
 (fav.length?rail('Favourite shows',fav,'My List'):'<div class="emptyFav"><h2>Favourite shows</h2><p>Save a title to make it your profile cover.</p>'+btn('Browse','Find anime')+'</div>')+
 section('Watch history',watched.slice(0,10).map(r=>card(r.t,r.ep,r.p)))+'<p class="credit">AneTIVI 1.1 · Build 17</p>';
}
function render(){
 const view={Downloads:downloads,Home:home,Browse:browse,Schedule:schedule,'My List':library,Profile:profile,Detail:details};
 $('app').className=page; $('nav').hidden=page==='Detail';
 $('app').innerHTML=header()+view[page]();
 if(page==='Detail'&&$('app').querySelector){const node=$('app').querySelector('.chosen');if(node)node.parentElement.scrollLeft=node.offsetLeft-12}
 observe();
 $('nav').innerHTML=tabs.filter(n=>n!=='Schedule').map(n=>'<button aria-label="'+(n==='Browse'?'Search':n==='My List'?'Bookmarks':n)+'" data-act="'+n+'" class="'+(page===n?'current':'')+'">'+(n==='Home'?brand:icon(n))+'</button>').join('');
}
function go(name: string){
 clearTimeout(typeTimer);typing=false;
 if(page==="Detail" && native.preload)native.preload("",0);
 page=name;$('sheet').hidden=true;window.scrollTo(0,0);
 if(name==='Home')refreshIfDue();
 if(name==='Schedule'){
  if(dates[0].toDateString()!==new Date().toDateString()){
   dates=Array.from({length:8},(_,i)=>{const d=new Date();d.setHours(0,0,0,0);d.setDate(d.getDate()+i);return d});
   scheduleCache={};day=0;
  }
  return loadDay(day);
 }
 if(name==='Browse'&&loading&&query){render();search(false,true);return;}
 render();
}
function back(){
 if(!$('sheet').hidden){$('sheet').hidden=true;return true}
 if(page==='Home')return false;
 go(page==='Detail'?previous:'Home');restore();return true;
}
let refreshing=false,lastRefresh=0;
function picks(rows){return [...new Map(rows.map(t=>[t.id,t])).values()]}
async function refresh(){
 if(refreshing)return;
 refreshing=true;lastRefresh=Date.now();
 try{
  const feed=await ask('home',{});
  if(!feed.items.length)throw Error();
  const current=hero>0?featured[hero].id:null;
  latest=register(feed.items);upcoming=register(feed.upcoming||[]);localStorage.upcoming=JSON.stringify(upcoming);
  ranked=register(feed.ranked||[]);
  featured=picks(feed.featured&&feed.featured.length?register(feed.featured):latest);
  hero=Math.max(0,featured.findIndex(t=>t.id===current));
  homeMsg='';lastRefresh=Date.now();
  localStorage.latest=JSON.stringify(latest);
  localStorage.carousel16=JSON.stringify(featured);
  localStorage.ranked=JSON.stringify(ranked);
 }catch(e){homeMsg='Offline · Saved catalogue'}
 refreshing=false;
 if(page==='Home'&&window.scrollY>=600&&$('hero')){$('hero').innerHTML=slides()}else if(page==='Home'){const rails=Array.from(document.querySelectorAll?.('.rail')||[]).map(x=>x.scrollLeft);render();document.querySelectorAll?.('.rail').forEach((x,i)=>x.scrollLeft=rails[i]||0)}else if(page==='Browse'&&!query&&!shelf)syncResults();
}
function refreshIfDue(){
 if(!document.hidden)observe();
 if(!document.hidden&&page==='Home'&&Date.now()-lastRefresh>=30000)refresh();
}
document.addEventListener('visibilitychange',()=>{refreshIfDue();if(!document.hidden&&user&&!syncBusy)cloudSync()});
setInterval(refreshIfDue,5000);
setInterval(()=>{if(!document.hidden&&page==='Home'&&featured?.length>1&&!touch&&window.scrollY<150&&!window.matchMedia('(prefers-reduced-motion: reduce)').matches)slide(hero+1)},6500);
function formData(form){return Object.fromEntries(new FormData(form).entries())}
document.addEventListener('submit',e=>{
 e.preventDefault();const form=e.target;
 if(form.id==='cloudAuth'){const v=formData(form);loginAction(v.action,v.email.trim(),v.password);return}
 if(form.id==='prefs'){
  const v=formData(form);data.name=v.name.trim().slice(0,30)||'Guest';data.theme=v.theme;data.quality=v.quality;
  dirty();appearance();native.configure?.(Number(v.quality),!!v.alerts);$('sheet').hidden=true;render();toast('Settings saved');return;
 }
 if(form.id==='profileform'){data.name=formData(form).name.trim().slice(0,30)||'Guest';dirty();$('sheet').hidden=true;render();toast('Profile saved')}
 if(form.id==='searchform'){query=$('query').value.trim();search()}
 if(form.id==='filterform'){
  filters=formData(form);for(const k in filters)if(!filters[k])delete filters[k];
  $('sheet').hidden=true;search();
 }
 if(form.id==='sourceform'){
  const s=formData(form);
  try{if(new URL(s.uri).protocol!=='https:')throw Error();addSource(s)}
  catch(err){toast('Enter a direct HTTPS video URL or choose a file')}
 }
});
document.addEventListener('click',e=>{
 if(e.target===$('sheet')){$('sheet').hidden=true;return}
 const b=e.target.closest('button');if(!b)return;
 if(b.dataset.open&&page==='Browse')storeTerm();
 if(b.dataset.open)return openTitle(b.dataset.open,Number(b.dataset.ep||1));
 const action=b.dataset.act;if(!action)return;
 if(action==='file')e.preventDefault();
 if(tabs.includes(action)){if(page==='Home'&&action!=='Home')stash();if(action==='Browse'&&page!=='Detail'){shelf='';query='';filters={};searchId++;loading=false} if(action==='Downloads')downloading=true;if(action==='My List')lib='Favourites';return go(action)}
 const [op,arg]=action.split(':'),i=Number(arg);
 if($('query'))query=$('query').value.trim();
 switch(op){
 case 'stars':case 'feeling':{
  const all=data.reactions||(data.reactions={}),v=all[selected.id]||(all[selected.id]={});
  v[op]=v[op]===i?null:i;save();
  const parent=b.closest('.review').parentElement;parent.innerHTML=reactions(selected);break;
 }
 case 'settings':settings();break;
 case 'about':about();break;
 case 'account':account();break;
 case 'register':account(true);break;
 case 'google':loginAction('google');break;
 case 'logout':loginAction('logout');break;
 case 'sync':cloudSync();break;
 case 'reset':{
  const field=$('cloudAuth').elements.email;
  if(field.reportValidity())loginAction('sendOobCode',field.value.trim());
  break;
 }
 case 'signin':$('sheet').hidden=true;native.signIn();break;
 case 'lock':native.lock();break;
 case 'cancelDL':native.cancelDownload();break;
 case 'removeDL':showSheet('Remove download?',btn('deleteDL:'+arg,'Remove from phone','primary'));break;
 case 'deleteDL':native.deleteDownload(arg);$('sheet').hidden=true;render();break;
 case 'offline':{
  const v=disk().items.find(x=>x.id===arg);if(!v)return;
  const p=progress[v.key];native.play(v.key,JSON.stringify({title:v.title,sources:[{uri:'offline:'+arg,server:'Phone',version:'Original',quality:'Offline'}],resume:p&&!p.done?p.pos||0:0}));break;
 }
 case 'retryfeed':loadPage();break;
 case 'chooseCover':coverMode();break;
 case 'cover':data.cover=arg;save();$('sheet').hidden=true;render();break;
 case 'moods':moodPicker();break;
 case 'mood':{
  const g=fields['genre[]'].find(x=>x[1].toLowerCase()===moods[i][2].toLowerCase());
  if(!g){toast('Genre unavailable');break}
  $('sheet').hidden=true;query='';filters={'genre[]':g[0],sort:'most-viewed'};stash();page='Browse';window.scrollTo(0,0);search();break;
 }
 case 'collection':clearTimeout(typeTimer);searchId++;stash();shelf=libraryPages[i].label;results=libraryPages[i].items;filters={};query='';notice='';more=loading=false;page='Browse';render();window.scrollTo(0,0);break;
 case 'edit':showSheet('Edit profile','<form id="profileform">'+field('name','Display name',data.name)+'<button class="primary">Save name</button></form>');break;
 case 'term':query=data.terms[i];search();break;
 case 'forget':data.terms.splice(i,1);save();syncResults();break;
 case 'shelf':stash();clearTimeout(typeTimer);searchId++;shelf=arg;results=arg==='Recommended'?suggestions():arg==='Upcoming'?upcoming:arg==='Latest'?latest:ranked.length?ranked:featured;filters={};query='';notice='';more=loading=false;page='Browse';render();window.scrollTo(0,0);break;
 case 'expand':b.textContent=$('syn').classList.toggle('all')?'View less':'View more';break;
 case 'hero':slide(i);break;
 case 'play':play();break;
 case 'back':back();break;
 case 'search':go('Browse');$('query').focus();break;
 case 'save':{
  const t=page==='Home'?featured[hero]:selected;
  const was=data.saved.includes(t.id);data.saved=was?data.saved.filter(id=>id!==t.id):[t.id,...data.saved];
  native.setFavourites?.(JSON.stringify(data.saved));remember(t);dirty();render();toast(was?'Removed from favourites':'Added to favourites');break;
 }
 case 'filters':filterSheet();break;
 case 'clear':clearTimeout(typeTimer);searchId++;shelf=query='';filters={};loading=false;render();break;
 case 'sub':case 'dub':filters={'language[]':op};search();break;
 case 'more':if(!loading)search(true,true);break;
 case 'local':page='Browse';filters={local:true};query='';search();break;
 case 'close':$('sheet').hidden=true;break;
 case 'day':loadDay(i);break;
 case 'retry':loadDay(day);break;
 case 'refresh':refresh();break;
 case 'show':query=scheduleCache[day][i].name;filters={};page='Browse';search();window.scrollTo(0,0);break;
 case 'season':openTitle(arg,1);break;
 case 'range':episode=i;render();break;
 case 'ep':episode=i;render();play();break;
 case 'attach':attach();break;
 case 'remove':data.sources[key(selected,episode)].splice(i,1);save();render();break;
 case 'file':pendingPick=formData($('sourceform'));native.chooseVideo(key(selected,episode));break;
 case 'history':lib='History';go('My List');break;
 case 'lib':lib=arg;render();break;
 }
});
document.addEventListener('error',e=>{if(e.target.tagName==='IMG'){const img=e.target;if(img.dataset.fallback){img.src=img.dataset.fallback;delete img.dataset.fallback}else img.className='broken'}},true);
let touch;
document.addEventListener('touchstart',e=>{touch=e.target.closest('#hero')?e.touches[0]:null},{passive:true});
document.addEventListener('touchend',e=>{
 if(!touch)return;
 const dx=e.changedTouches[0].clientX-touch.clientX,dy=e.changedTouches[0].clientY-touch.clientY;
 if(Math.abs(dx)>55&&Math.abs(dx)>Math.abs(dy)){slide(hero+(dx<0?1:-1))}
 touch=null;
},{passive:true});
window.AnipekUI={
 response(token,text,error){const c=calls.get(token);if(!c)return;calls.delete(token);if(error)c.reject(error);else c.resolve(JSON.parse(text))},
 picked(k,uri,error){if(error)toast(error);if(uri&&pendingPick&&selected&&k===key(selected,episode))addSource(Object.assign({},pendingPick,{uri}));pendingPick=null},
 authenticated(){location.reload()},
 authMessage(msg){authBusy=false;if($('authStatus')&&!$('sheet').hidden)$('authStatus').textContent=msg;else toast(msg)},
 cloudProfile(id,json){
  if(id!==user)return;
  const p=JSON.parse(json);
  if(p.at<=(data.cloudAt||0)||!Number.isSafeInteger(p.at)||!Array.isArray(p.ids))return;
  data.cloudAt=p.at;data.name=String(p.name||'Guest').slice(0,30);
  data.saved=p.ids.filter(x=>typeof x==='string'&&/^[a-zA-Z0-9_-]{1,180}$/.test(x));
  for(const k of data.saved){
   const t=p.titles?.[k]||{};
   if(!catalog.get(k)?.img)register([{id:k,name:String(t.name||k),img:String(t.img||''),format:String(t.format||'')}]);
   data.titles[k]=catalog.get(k);
  }
  native.setFavourites(JSON.stringify(data.saved));save();
 },
 cloudDone(id,msg){
  if(id!==user)return;
  syncBusy=false;syncStatus=msg||'Synced at '+new Date().toLocaleTimeString();
  if($('syncState'))$('syncState').textContent=syncStatus;
  readLibrary();save();if(page==='Profile'||page==='My List'||(page==='Home'&&!window.scrollY))render();
  if(syncAgain){syncAgain=false;cloudSync()}
 },
 played(){const before=JSON.stringify(data.saved);readLibrary();if(JSON.stringify(data.saved)!==before)dirty();else{save();cloudSync()}render()},
 back
};
async function start(){
 appearance();
 const resources=await Promise.all(['featured','seed','filters'].map(n=>fetch(n+'.json').then(r=>r.json())));
 const real=id=>!/^studio-\d+$/.test(id);
 data.saved=data.saved.filter(real);
 register(Object.values(data.titles).filter(t=>real(t.id)));
 const seed=register(resources[0].filter(t=>t.cachedBanner));
 ranked=register(JSON.parse(localStorage.ranked||'[]'));
 latest=register(resources[1]);upcoming=register(JSON.parse(localStorage.upcoming||"[]"));
 if(localStorage.latest)latest=register(JSON.parse(localStorage.latest));
 featured=picks(localStorage.carousel16?register(JSON.parse(localStorage.carousel16)):seed);
 fields=resources[2];homeMsg='Checking for updates…';
 readLibrary();
 dates=Array.from({length:8},(_,i)=>{const d=new Date();d.setHours(0,0,0,0);d.setDate(d.getDate()+i);return d});
 render();refresh();cloudSync();
 if($('splash')?.classList)$('splash').classList.add('ready');
}
start().catch(e=>{$('app').textContent='Could not load AneTIVI. '+e.message});
