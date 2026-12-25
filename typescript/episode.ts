(function (wanted: {version:string,server:string} | null) {
  const groupRoot=document.querySelector('#w-servers');
  const player=document.querySelector('#player');
  if (!groupRoot || !player) return null;
  // Use the episode page's own Auto Play switch, once its controls are ready.
  if(!window.anetiviAutoplay){
    const toggle=document.querySelector('#controls .auto-play[data-name="auto_play"]');
    if(toggle && toggle.querySelector('.fa-square') && typeof toggle.click==='function')toggle.click();
    if(toggle && toggle.querySelector('.fa-check'))window.anetiviAutoplay=true;
  }
  const options=[];
  const buttons=[];
  for (const group of groupRoot.querySelectorAll('.type')) {
    const label=group.textContent.trim().match(/^(?:soft\s*)?(sub|dub)\b/i);
    const firstLine=group.innerText.trim().split('\n')[0];
    const version=label ? label[1] : (/dub/i.test(firstLine)?'Dub':/sub/i.test(firstLine)?'Sub':'');
    if (!version) continue;
    for (const button of group.querySelectorAll('li')) {
      const name=(button.innerText.trim() || button.textContent.trim()).slice(0,48);
      if (!name || button.hidden || getComputedStyle(button).display==='none') continue;
      buttons.push(button);
      const server=/^vidstream[\s_–—-]*1$/i.test(name)?'Vidstream-1':name;
      options.push({version:version.toUpperCase(),server});
    }
  }
  if (!buttons.length) return null;
  const current=buttons.findIndex(el=>el.classList.contains('active'));
  const version=wanted?wanted.version:(window.anipekVersion||options[Math.max(0,current)].version);
  const server=wanted?wanted.server:'Vidstream-1';
  const selected=options.findIndex(o=>o.server===server && o.version===version);
  if (selected<0) {
    if(!window.anipekListAt)window.anipekListAt=Date.now();
    if(Date.now()-window.anipekListAt<500)return null;
    return {options,missing:true,version,server};
  }
  window.anipekVersion=version;
  const mounted=player.querySelector('iframe')||player.querySelector('video');
  const address=mounted && (mounted.currentSrc||mounted.src||'');
  if (!window.episodeSelectionMade) {
    window.episodeSelectionMade=true;
    window.anipekOld=null;
    if (selected!==current) {
      if(mounted && address && address!=='about:blank')window.anipekOld={node:mounted,address};
      buttons[selected].click();
    }

    return {options,selected,waiting:!!window.anipekOld};
  }
  const old=window.anipekOld;
  if ((current>=0 && current!==selected) ||
      (old && (!mounted || !address || address==='about:blank' ||
        (mounted===old.node && address===old.address)))) return {options,selected,waiting:true};
  window.anipekOld=null;
  const play=player.querySelector('.play');
  if (!window.episodePlayRequested && play && !player.querySelector('iframe,video')) {
    window.episodePlayRequested=true;
    play.click();
  }
  const video=player.querySelector('video');
  const frame=player.querySelector('iframe');
  // Keep the original player frame in place so that loading and user gestures work.
  const media=frame||video;
  if(media && media.parentElement && !media.classList.contains('anipek-video')){
    let style=document.getElementById('anipek-stage');
    if(!style){
      style=document.createElement('style');
      style.id='anipek-stage';
      style.textContent='html,body{background:black!important;overflow:hidden!important;margin:0!important;padding:0!important;width:100%!important;height:100%!important}body *{visibility:hidden!important;pointer-events:none!important}body .anipek-path{transform:none!important;filter:none!important;overflow:visible!important;opacity:1!important;contain:none!important;position:static!important}body #player .anipek-video{visibility:visible!important;pointer-events:auto!important;display:block!important;position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;z-index:2147483647!important;margin:0!important;border:0!important}';
      document.head.appendChild(style);
    }
    for(let p=media.parentElement;p&&p!==document.body;p=p.parentElement)p.classList.add('anipek-path');
    media.classList.add('anipek-video');
    if(video){
      video.controls=true;
      video.playsInline=true;
      video.autoplay=true;
      if(video.paused && typeof video.play==='function'){
        const start=video.play();
        if(start && start.catch)start.catch(()=>{});
      }
    }
  }
  const src=video && (video.currentSrc||video.src||(video.querySelector('source')||{}).src);
  const usable=media && media.classList.contains('anipek-video') && getComputedStyle(media).visibility==='visible';
  return {options,selected,embedded:!!usable,src:src||''};
})
