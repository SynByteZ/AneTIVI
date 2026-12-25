const fs=require('fs'),vm=require('vm'),assert=require('assert');
process.chdir('app/src/main/assets');
const els={},events={};
global.document={getElementById:id=>els[id]??={hidden:true,value:""},addEventListener:(k,fn)=>events[k]=fn};
global.localStorage={};global.window=global;window.scrollTo=()=>{};
global.fetch=async file=>({json:()=>JSON.parse(fs.readFileSync(file))});
const feed=JSON.parse(fs.readFileSync('../../../../tests/feed.json'));
const saved={},callsMade=[];
global.setInterval=()=>{};
localStorage.anipek=JSON.stringify({name:'Guest',titles:{'studio-0':{id:'studio-0',name:'Night Signal'}},saved:['studio-0'],recent:{},sources:{}});
global.AnipekNative={drainProgress:()=>JSON.stringify(saved),catalogue:(t,k)=>AnipekUI.response(t,JSON.stringify(feed),k==='home'?'':'offline'),play:(k,p)=>{callsMade.push([k,JSON.parse(p)]);saved[k]={pos:5500,duration:20000,at:1};AnipekUI.played()}};
vm.runInThisContext(fs.readFileSync('app.js','utf8'));
setImmediate(async()=>{
 assert(!els.app.innerHTML.includes('Night Signal'));assert(els.app.innerHTML.includes('Overgeared'));assert(els.app.innerHTML.includes('Trending Now'));
 const click=act=>events.click({target:{closest:()=>({dataset:{act}})}});
 click('save');click('play');assert(els.app.innerHTML.includes('Continue watching'));go('My List');assert(els.app.innerHTML.includes('Overgeared'));go('Browse');filterSheet();assert(els.sheet.innerHTML.includes('Genre'));go('Profile');go('Schedule');
 const actual=latest.find(t=>t.id.includes('kashita'));assert(actual);await openTitle(actual.id,1);
 assert(!/anikoto/i.test(els.app.innerHTML));assert(els.app.innerHTML.includes('Play ep 1'));
 click('ep:1');click('ep:2');click('ep:1');
 assert.deepEqual(callsMade.map(x=>x[1].episode),[1,1,2,1]);assert.equal(callsMade[3][1].resume,5500);
 assert.equal(callsMade[1][1].id,actual.id);
 assert(callsMade[1][1].sources.length===0);
 go('Home');assert(els.app.innerHTML.includes('Recently opened'));console.log('UI episode navigation and resume passed');
 const groups=['SUB','DUB'].map((type,i)=>({innerText:type+'\nVidstream-2 Vidstream-1',textContent:type+' Vidstream-2 Vidstream-1',querySelectorAll:()=>buttons.slice(2*i,2*i+2)}));
 let active=0;
 const buttons=[0,1,2,3].map(i=>({classList:{contains:()=>active===i},innerText:'Vidstream-'+(2-i%2),click:()=>active=i}));

 const classes=new Set(), frame={parentElement:{classList:{add(){}}},classList:{add:v=>classes.add(v),contains:v=>classes.has(v)}};
 let addedStyle, visible=true, attached=true;
 document.getElementById=id=>id==='anipek-stage'?addedStyle:els[id];
 document.createElement=()=>({});
 document.head={appendChild:node=>addedStyle=node};
 global.getComputedStyle=()=>({display:'block',visibility:visible?'visible':'hidden'});
 global.document.querySelector=selector=>selector==='#w-servers'?{querySelectorAll:()=>groups}:{querySelector:k=>k==='iframe'&&attached?frame:null};
 const resolve=vm.runInThisContext(fs.readFileSync('episode.js','utf8'));
 const chosen={version:'DUB',server:'Vidstream-1'};
 for(const name of ['Vidstream-1','VIDSTREAM1','Vidstream 1','vidstream_1']){
   for(const initial of [0,1,2,3]){
     buttons[1].innerText=buttons[3].innerText=name;
     active=initial; window.episodeSelectionMade=false; window.anipekVersion=null;
     const r=resolve(null);
     assert.equal(r.selected,initial<2?1:3);assert.equal(active,r.selected);
     assert.equal(r.options[r.selected].server,'Vidstream-1');
   }
 }
 window.episodeSelectionMade=false;
 assert.equal(resolve({version:'SUB',server:'Vidstream-2'}).selected,0);
 assert.equal(active,0);
 buttons[1].innerText='Vidstream-10';window.anipekVersion=null;
 assert.equal(resolve(null),null);window.anipekListAt=Date.now()-600;
 assert(resolve(null).missing);assert.equal(active,0);
 buttons[1].innerText='Vidstream-1';
 assert.equal(resolve(null).options.length,4);window.episodeSelectionMade=false;assert.equal(resolve(chosen).selected,3);assert.equal(active,3);assert(resolve(chosen).embedded);
 assert(addedStyle.textContent.includes('body #player .anipek-video'));
 buttons.forEach(b=>{b.textContent=b.innerText;b.innerText=''});
 assert(resolve(chosen).embedded);
 visible=false;assert(!resolve(chosen).embedded);
 visible=true;attached=false;assert(!resolve(chosen).embedded);
 assert(resolve({version:'DUB',server:'Gone'}).missing);
 console.log('Server selection passed with a simulated four-entry server list');
});
