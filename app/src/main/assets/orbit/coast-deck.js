// All artwork is drawn locally. No remote fonts or media.
export const tracks = [
  { room:'main', title:'主聊天', code:'01', name:'Coast Mix', note:'KRYO  +  MYRI', bpm:78, notes:[62,69,73,76,74,69,66,64,59,66,69,74,73,69,64,66] },
  { room:'radio', title:'无线电波', code:'02', name:'Night FM', note:'ORBIT  •  07.11', bpm:92, notes:[57,64,67,71,74,71,67,64,53,60,64,69,72,69,64,60] },
  { room:'lighthouse', title:'灯塔来信', code:'03', name:'Sea Mail', note:'TO  THE  COAST', bpm:68, notes:[60,67,71,76,79,76,71,67,57,64,67,72,74,72,67,64] }
];
const ink = '#282632';
const cap = 'stroke-linecap="round" stroke-linejoin="round"';
const vec = (box,content,cls='') => '<svg xmlns="http://www.w3.org/2000/svg" class="'+cls+'" viewBox="'+box+'" aria-hidden="true" focusable="false">'+content+'</svg>';
const seq = (n, draw) => Array.from({length:n},(_,i)=>draw(i)).join('');
const stickerArt = [
  // A white wolf with her nose tucked against a tiny horned snake.
  `<path d="M15 80Q-1 69 14 47L17 15Q18 8 25 13L42 29Q53 25 61 28L77 12Q84 6 84 21L87 50Q101 57 109 77L98 92L48 96L26 92Z" fill="#fff9e6" stroke="#fff9e6" stroke-width="11" ${cap}/>
   <path d="M16 47Q13 33 19 14Q20 10 25 15L42 31Q51 28 61 30L78 13Q82 10 82 18Q86 34 83 48L90 59L86 60Q94 78 73 84Q39 95 16 78L8 70L13 69L8 63L13 61L10 57Z" fill="#fffbee" stroke="${ink}" stroke-width="3.4" ${cap}/>
   <path fill="#e99578" d="M22 23L35 34L21 41ZM76 22L78 40L67 34Z"/><path fill="#edc35e" d="M39 32L45 31L39 41L49 35L50 30L57 30L50 43L35 46Z"/>
   <g fill="${ink}"><ellipse cx="26" cy="54" rx="4.4" ry="5.5"/><ellipse cx="58" cy="53" rx="4.4" ry="5.5"/></g><g fill="#fffbee"><circle cx="25" cy="52" r="1.7"/><circle cx="57" cy="51" r="1.7"/></g><path d="M36 65q4 6 7 -1q4 6 8 0" fill="none" stroke="${ink}" stroke-width="3.2" ${cap}/><path d="M37 59q1 -4 11 -1q1 4 -5 6q-5 -1 -6 -5" fill="${ink}"/><path d="M21 62h6m32 -1h5" stroke="#f39a83" stroke-width="6" ${cap}/>
   <path d="M69 80C91 98 116 81 104 64Q102 60 96 59M87 83Q58 90 50 82" fill="none" stroke="${ink}" stroke-width="15" ${cap}/>
   <path d="M70 79C91 95 112 83 103 66" fill="none" stroke="#d39b41" stroke-width="2" stroke-dasharray="4 4" ${cap}/>
   <path d="M74 52L70 40L82 48L92 44L96 33L101 50" fill="#f5c250" stroke="${ink}" stroke-width="3" ${cap}/>
   <path d="M68 58Q71 44 93 45Q107 45 107 60Q105 70 87 71L75 70Q61 67 68 58" fill="${ink}"/><g fill="#ffd374"><ellipse cx="78" cy="56" rx="3" ry="4"/><ellipse cx="96" cy="55" rx="3" ry="4"/></g><g fill="#fffbea"><circle cx="77.4" cy="54.5" r="1.2"/><circle cx="95.4" cy="53.5" r="1.2"/></g><path d="M84 62q3 3 6 -1" fill="none" stroke="#ffd374" stroke-width="1.7" ${cap}/><path d="M73 62h3m22 -1h3" stroke="#dc967e" stroke-width="2.5" ${cap}/><path d="M67 65l-6 1l-3 3m3 -3l-3 -1" fill="none" stroke="#d8544b" stroke-width="2" ${cap}/>
   <path d="M21 81q0 -12 11 -9q12 3 8 15q-1 6 -13 3Q20 89 21 81ZM47 84q1 -14 10 -12q12 1 11 13q-1 8 -13 7q-9 0 -8 -8Z" stroke="${ink}" stroke-width="3.1" fill="#fffbee"/><path d="M29 89v-5m5 6v-4m20 5v-5m6 5v-4" stroke="${ink}" stroke-width="2" ${cap}/>
   <path d="M95 13q-2 -11 7 -9q5 0 6 6q10 -8 12 1q2 7 -14 14Z" fill="#ef5846" stroke="#fff9e6" stroke-width="4" ${cap}/>`,
  `<g stroke="#fffaea" stroke-width="10" ${cap}><path d="M13 48L7 16L43 25Q72 13 79 25L107 17L99 51Q110 85 78 86L63 98L41 90Q8 90 13 48Z" fill="#fffaea"/></g>
  <g stroke="#4b3027" stroke-width="3.5" ${cap}><path d="M30 55Q8 47 8 20Q6 14 16 17Q36 18 44 35M73 31Q92 34 102 15Q111 25 95 52" fill="#ef9340"/><path d="M19 58Q15 18 59 20Q96 20 99 57Q102 87 60 88Q21 88 19 58Z" fill="#ffbb55"/><path d="M30 64Q31 45 50 50Q58 55 66 50Q89 41 91 63Q90 82 60 82Q31 82 30 64Z" fill="#fff5cd"/>
  <path d="M55 86L36 78L38 97L56 91L75 97L78 79L59 86Z" fill="#478881"/><path d="M51 64q6 6 11 -1" fill="none"/></g>
  <g fill="#41312b"><ellipse cx="41" cy="57" rx="6" ry="8"/><ellipse cx="74" cy="57" rx="6" ry="8"/></g><g fill="#fffbed"><path d="m41 51 1.1 2.4 2.3 1.1-2.3 1.1L41 58l-1.1-2.4-2.3-1.1 2.3-1.1Zm33 0 1.1 2.4 2.3 1.1-2.3 1.1L74 58l-1.1-2.4-2.3-1.1 2.3-1.1Z"/><circle cx="43" cy="61" r="1.2"/><circle cx="76" cy="61" r="1.2"/></g><path d="M32 65h4m43 0h4" stroke="#eeaa77" stroke-width="3.6" ${cap}/><path d="M52 31q7 -12 12 -6t-2 9" stroke="#fff0af" stroke-width="4" fill="none" ${cap}/><path d="M94 12l3 7 8 3 -8 3 -3 8 -3 -8 -8 -3 8 -3Z" fill="#fff4a3" stroke="#fff9ed" stroke-width="3"/>`,
  `<g transform="rotate(-22 61 54)" ${cap}><g fill="none" stroke="#fff9eb" stroke-width="10"><ellipse cx="61" cy="57" rx="57" ry="15"/><path d="M50 27L34 5M67 26L86 1M93 46L114 30"/><circle cx="59" cy="52" r="32"/></g><g fill="none" stroke="#293549" stroke-width="3.5"><path d="M50 27L34 5M67 26L86 1M93 46L114 30"/><circle cx="59" cy="52" r="32" fill="#b6ced2"/><path d="M39 29Q63 48 81 29M31 70Q59 49 87 71" stroke="#fefae2" stroke-width="5"/><circle cx="59" cy="51" r="16" fill="#354158"/><path d="M51 50L55 41L59 45L65 42L67 54Q60 63 51 54Z" fill="#fffee7" stroke="none"/><path d="M29 46Q-5 49 7 62Q23 79 93 69Q136 60 92 48" stroke="#df5740"/></g>
  <circle cx="34" cy="5" r="4" fill="#ee5c43"/><circle cx="87" cy="2" r="4" fill="#ee5c43"/><path d="M23 76l3 9 10 2 -8 5 2 8 -8 -5 -9 4 4 -9 -6 -6 9 1Z" fill="#f1ac32" stroke="#fff9eb" stroke-width="4"/></g>`
];
export function decal(i) { return i===3 ? '' : vec('-5 -8 135 118',stickerArt[i],'ec-decal'); }
// The print and foil travel together. The lens and hub stay fixed.
export function disc(i) {
 const t=tracks[i], id='orbit'+i;
 const [deep,sea,light,sun]=[
   ['#143650','#187387','#8ad9cc','#fa6133'],
   ['#22264f','#534e97','#b9b6fc','#ffd373'],
   ['#5b2936','#b44343','#fb9964','#dc422b']
 ][i];
 const stars=seq(38,k=>{
   const x=24+(k*157)%427, y=98+(k*k*19+19*k)%227;
   if(Math.abs(x-240)<85 && y<300)return '';
   return `<path d="M-1 0L-.18 -.18 0 -1 .18 -.18 1 0 .18 .18 0 1 -.18 .18Z" transform="translate(${x} ${y}) scale(${k%7===0?10:3+k%4})" fill="${k%4===0?sun:deep}"/>`;
 });
 const sky=[
  `<circle cx="319" cy="308" r="51" fill="${sun}"/>
   <path d="M40 292h120m-76 13h42m182-31h88m-49 10h39m-124 47h108m-136-6h70" stroke="#fff7db" stroke-width="4"/>
   <path d="M96 241q18-7 33 9 7-23 34-23-22 6-31 34-18-19-36-20Zm240-18q10-6 23 4 8-14 24-13-16 4-23 20-13-10-24-11Z"/>`,
  `<circle cx="342" cy="269" r="56" fill="${sun}"/><path d="M295 238a56 56 0 0 0 94 62 56 56 0 0 1-94-62" fill="#e7954a"/>
   <ellipse cx="342" cy="269" rx="90" ry="13" transform="rotate(-26 342 269)" fill="none" stroke="${deep}" stroke-width="4" stroke-dasharray="285 79 46 170"/>
   <g stroke="${deep}" fill="none" stroke-width="6"><path d="M95 330l31-86 31 86m-51-28h40l-33-23h26l-33 23M110 226q-17 17 0 32m32-32q17 17 0 32m-45-45q-28 29 0 58m58-58q28 29 0 58"/></g><circle cx="126" cy="243" r="9" fill="${sun}"/>`,
  `<path d="M325 221L460 176V241Z" fill="#ffeaa3"/><circle cx="124" cy="301" r="53" fill="${sun}"/>
   <path d="M291 336l16-102h35l15 102ZM298 210l26-22 26 22v7h-52Zm-2 18h56v9h-56Z"/><path d="M308 217h32v11h-32Z" fill="#fffacb"/><path d="M308 242h33l4 26-42-15ZM300 272l47 17 3 23-54-20Z" fill="#fef5ce"/><path d="M265 344l36-31 36 4 20-15 64 21 22 32Z"/>`
 ][i];
 const seaLines=seq(35,k=>`<path d="M${60+k*41%350} ${346+(k*23)%106}q10 -4 ${14+k%14} -2" opacity="${.22+(k%4)*.17}" stroke="${k%6?light:'#fff9d8'}" stroke-width="${1+k%3}" fill="none"/>`);
 return `<span class="ec-spinner">${vec('0 0 480 480',`
 <defs>
  <clipPath id="${id}Mask"><circle cx="240" cy="240" r="223"/></clipPath>
  <path id="${id}Top" d="M29 240a211 211 0 0 1 422 0"/>
  <path id="${id}Bottom" d="M36 240a204 204 0 0 0 408 0"/>
  <pattern id="${id}Dots" width="7" height="7" patternUnits="userSpaceOnUse"><circle cx="3" cy="3" r="1.65" fill="${deep}"/></pattern>
 </defs>
 <g fill="${deep}" clip-path="url(#${id}Mask)">
  <circle cx="240" cy="240" r="222" stroke="${deep}" opacity=".7" fill="none" stroke-width="2"/>
  <circle cx="240" cy="240" r="203" stroke="${deep}" opacity=".55" fill="none" stroke-width="1" stroke-dasharray="1 5"/>
  ${stars}${sky}
  <path fill="${light}" d="M0 318q48-30 97 1t104 15q48-13 77-1t100-9q50-26 102-3v160H0Z"/>
  <path fill="url(#${id}Dots)" d="M25 305q54 2 81 26t103-2q60-16 88 19l-4 63H0Z"/>
  <path fill="${sea}" d="M-10 295Q35 338 75 313T180 337Q207 355 242 341T332 349T401 322T495 277V480H0Z"/>
  <path fill="#f5f3d3" d="M53 352q28-58 80-48t83 45q-36-21-64-17 10 2 15 12-23-8-47 2 20-13 12-22-19-16-79 28Zm170 28q43-59 129-18 63 17 114-43-12 71-109 62-88-39-134-1Z"/>
  <path d="M0 387q57-20 79-47t62-20q-24 4-22 17t48 26q40 18 102 5t103 14q51 7 108-49v150H0Z"/>
  <path d="M0 381q83-14 98-44-14 49-98 69ZM188 392q64-24 122-6-48-10-122 6Zm124 14q38-13 86-6-40-1-86 6Z" fill="${light}"/>
  ${seaLines}
  <g text-anchor="middle" font-family="ui-monospace,monospace" font-weight="700">
   <text font-size="10" letter-spacing="2.8"><textPath href="#${id}Top" startOffset="50%">ELEMENTERA COAST　✦　COMPACT DISC　/　${t.code}</textPath></text>
   <text x="240" y="128" font-size="58" font-family="Georgia,serif" font-weight="bold" font-style="italic" letter-spacing="-3">${t.name}</text>
   <text x="240" y="152" font-size="12" letter-spacing="3.2">${t.note}</text>
   <text font-size="11" fill="#fff9d8" letter-spacing="3"><textPath href="#${id}Bottom" startOffset="50%">✦　ORBIT　·　07 / 11　✦</textPath></text>
  </g>
 </g>
 <circle cx="240" cy="240" r="229" fill="none" stroke="#fff" stroke-opacity=".65" stroke-width="2"/>
 <circle cx="240" cy="240" r="67" fill="#efefe884" stroke="${deep}" stroke-opacity=".45"/>
 <circle cx="240" cy="240" r="61" fill="none" stroke="white" stroke-width="3" opacity=".7"/>`,'ec-print')}</span>`;
}
function cable(mobile) {
 const d=mobile?'M147 878v103c0 119-116 109-116 241q0 87 150 87':'M402 103V81C402-26 601-2 588 84C579 149 498 118 540 69C605-6 817-6 817 143V204';
 const plug=(x,y,a)=>`<g transform="translate(${x} ${y}) rotate(${a})"><rect x="-10" y="-48" width="20" height="53" rx="5" fill="#1d2a33"/><rect x="-15" y="-25" width="30" height="36" rx="5" fill="#192835"/><path d="M-10 -22V9" stroke="#667680" stroke-width="4"/><path d="M-9 -43H9m-18 6H9m-18 6H9" stroke="#101a21" stroke-width="3"/><path d="M-14 -9H14" stroke="#ed7342" stroke-width="4"/></g>`;
 return vec(mobile?'0 0 1000 1900':'0 0 1000 660',`<g fill="none" stroke-linecap="round" stroke-linejoin="round">
  <path d="${d}" stroke="#162530" stroke-width="${mobile?22:14}"/>
  <path d="${d}" stroke="#3c5160" stroke-width="${mobile?13:8}" transform="translate(-1 -1)"/>
  <path d="${d}" stroke="#94aaad" stroke-width="2" opacity=".68" transform="translate(-2 -3)"/>
  <path d="${d}" stroke="#162530" stroke-width="${mobile?18:12}" stroke-dasharray="1 4" opacity=".45"/></g>
  ${mobile?plug(147,910,180)+plug(173,1309,-90):plug(402,95,0)+plug(817,188,0)}`,'ec-wire '+(mobile?'vertical':'wide'));
}
const symbols = {
  open:'<path d="M21 4v10H4m6-6-6 6 6 6" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linejoin="round"/>',
  main:'<path fill="none" stroke="currentColor" stroke-width="2" d="M3 4h18v13H11l-5 4v-4H3zM7 10h2m2 0h2m2 0h2"/>',
  radio:'<path fill="none" stroke="currentColor" stroke-width="2" d="M8 5q-7 6 0 12M5 2q-10 9 0 18M16 5q7 6 0 12m3-15q10 9 0 18M12 11v11M8 21h8"/><circle cx="12" cy="11" r="3"/>',
  lighthouse:'<path fill="none" stroke="currentColor" stroke-width="2" d="M2 5h20v14H2zM2 5l10 8L22 5"/>',
  next:'<path d="M9 5l7 7-7 7" stroke="currentColor" stroke-width="2" fill="none"/>',
  play:'<path d="M6 3L21 12L6 21Z"/>', pause:'<path d="M5 4h5v16H5ZM14 4h5v16h-5Z"/>',
  sticker:'<path d="M21 12a9 9 0 1 0-9 9q2 0 4-2l3-3q2-2 2-4ZM13 21v-4a4 4 0 0 1 4-4h4M8 8v3m5-3v3m-6 2q2 3 4 2" fill="none" stroke="currentColor" stroke-width="2"/>',
  skin:'<path d="M2 7h5m5 0h10M2 17h11m5 0h4" stroke="currentColor" stroke-width="2"/><g stroke="currentColor" stroke-width="2" fill="none"><circle cx="9" cy="7" r="3"/><circle cx="15" cy="17" r="3"/></g>',
  close:'<path stroke="currentColor" d="M6 6L18 18M6 18L18 6" stroke-width="2.4"/>',
  left:'<path fill="none" stroke="currentColor" stroke-width="2" d="M14 5l-7 7 7 7"/>'
};
export const glyph = key => vec('0 0 24 24',symbols[key],'ec-glyph');
const faces = ['原版奶油','石墨黑','莓果粉','白沙金','海盐灰绿'];
const stickerNames = ['狼与蛇','点点','伴旅号','不贴'];
function shellHTML(closable) {
 const logo=vec('0 0 72 48','<circle cx="36" cy="24" r="18" fill="currentColor"/><ellipse cx="36" cy="24" rx="34" ry="8" transform="rotate(-24 36 24)" stroke="currentColor" fill="none" stroke-width="3"/><path d="M19 32Q35 30 54 17" stroke="var(--face)" fill="none" stroke-width="3"/><circle cx="54" cy="8" r="5" fill="#ed6836"/>');
 const key=(name,title,channel)=>`<button type="button" class="ec-key" data-do="${channel==null?name:'track'}" ${channel==null?'':`data-channel="${channel}" aria-label="${tracks[channel].title}"`}><span>${glyph(name)}<b>${title}</b></span></button>`;
 return `<div class="ec-unit" data-case="0">
  ${cable(false)}${cable(true)}
  <div class="ec-deckbox">
   <div class="ec-shell">
    <div class="ec-head">${logo}<strong>ORBIT</strong><span>EC–0711</span><i class="ec-led"></i></div>
    <button type="button" class="ec-glass" data-do="playDisc" aria-label="播放光碟">
     <span class="ec-record"></span><span class="ec-spindle"></span><span class="ec-glint"></span>
    </button>
    <div class="ec-base"><i></i><span>STEREO　/　CD</span></div>
    <button type="button" class="ec-sticker" data-do="sticker" aria-label="换一张贴纸"></button>
   </div>
  </div>
  <div class="ec-padbox">
   <div class="ec-pad">
    <div class="ec-cap"><i></i> COAST LINK <span>✦</span> <i></i></div>
    <button type="button" class="ec-lcd" data-do="open"><span class="ec-pic"></span>
      <span class="ec-label" aria-live="polite"><small></small><b></b></span>
      <span class="ec-out"><span class="ec-levels" aria-hidden="true">${seq(13,i=>`<i style="--h:${[23,50,33,80,47,93,64,32,60,82,44,26,51][i]}%;--d:${.37+(i*7%5)*.09}s"></i>`)}</span><span class="ec-time">00:00</span></span>
    </button>
    <div class="ec-keys">${tracks.map((t,i)=>key(t.room,['聊天','电波','来信'][i],i)).join('')}${key('play','播放')}${key('sticker','贴纸')}${key('skin','外观')}${key('open','进入房间')}</div>
    <div class="ec-tray" hidden><div class="ec-trayhead"><strong></strong><button type="button" data-do="dismiss" aria-label="收起">${glyph('close')}</button></div><div class="ec-options"></div></div>
   </div>
  </div>
  ${closable?'<button type="button" class="ec-exit" data-do="close" aria-label="关闭光碟机">'+glyph('close')+'</button>':''}
 </div>`;
}
function landscape(i) {
  const scene = [
   '<path d="M0 35h4v-3h3v-3h4v-4h4v-3h3v-5h4v4h3v5h5v3h4v-4h3v-3h3v4h4v4h4v6H0ZM0 39h12v2H0Zm14 0h21v2H14Zm4 5h28v2H18Z"/><circle cx="34" cy="11" r="6"/><path d="M14 26l6 -6 6 8 -5 -2 -2 2 -2 -3Z" fill="var(--ec-lcd)"/>',
   '<path d="M12 37h24v3H12ZM21 33l3 -19 4 19ZM22 10h4v5h-4ZM16 6Q7 12 16 20L13 22Q2 12 13 4ZM32 6Q41 12 32 20L35 22Q46 12 35 4Z"/>',
   '<path d="M3 35h11v-4h5l2 -18h9l3 18h4v4h9v6H3ZM18 11l7 -7 8 7ZM21 16L3 20V11Z"/><path fill="var(--ec-lcd)" d="M22 19h7v5h-7Z"/>'
  ];
  return vec('0 0 48 48',scene[i]);
}
// Quiet, generated bell loops. Audio starts on an explicit disc or play key press.
function makePlayer(report, onHidden) {
 let ctx, bus, interval, track, started, elapsed=0, nextNote=0, step=0;
 const now = () => elapsed+(interval?ctx.currentTime-started:0);
 function pulse() {
   if (document.hidden) { onHidden(); return; }
   const beat=30/track.bpm;
   while(nextNote<ctx.currentTime+.12) {
     if(nextNote<ctx.currentTime-.1) nextNote=ctx.currentTime;
     const n=track.notes[step%track.notes.length];
     const tone=(note,level,dur)=>{
       const osc=ctx.createOscillator(), v=ctx.createGain();
       osc.frequency.value=440*2**((note-69)/12);
       osc.type='sine';
       v.gain.setValueAtTime(0,nextNote);
       v.gain.linearRampToValueAtTime(level,nextNote+.028);
       v.gain.exponentialRampToValueAtTime(.0001,nextNote+dur);
       osc.connect(v).connect(bus); osc.start(nextNote); osc.stop(nextNote+dur+.01);
     };
     tone(n,.105,beat*3.2);
     if(step%4===0) tone(track.notes[step%16-(step%8)]-12,.072,beat*4);
     if(step%2===0) tone(n+12,.016,.42);
     step++; nextNote+=beat;
   }
   report(Math.floor(now()));
   interval=setTimeout(pulse,80);
 }
 function pause(reset=false){
   if(interval){
     elapsed=now(); clearTimeout(interval); interval=null;
     const fading=bus;
     fading.gain.setTargetAtTime(0,ctx.currentTime,.018);
     setTimeout(()=>fading.disconnect(),150);
   }
   if(reset) {elapsed=0;step=0;report(0);}
 }
 function play(t) {
   const Audio=globalThis.AudioContext||globalThis.webkitAudioContext;
   if(!Audio) return false;
   ctx??=new Audio();
   const current=ctx.createGain();
   ctx.resume().catch(()=>{if(bus===current && interval){pause();report(-1);}});
   bus=current; bus.connect(ctx.destination);
   track=t; started=ctx.currentTime; nextNote=started+.04;
   interval=setTimeout(pulse,0); return true;
 }
 return {play,pause,dispose(){pause(true);ctx?.close().catch(()=>{});}};
}
export function mountDeck(host, {onOpen, onClose, onChange, selection = [0,0,0]}={}) {
 host.innerHTML=shellHTML(Boolean(onClose));
 const $=s=>host.querySelector(s), unit=$('.ec-unit'), tray=$('.ec-tray'), time=$('.ec-time');
 let [index, sticker, skin] = selection;
 let playing=false, menu='', trigger=null;
 const simple=()=>globalThis.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
 let motion;
 const player=makePlayer(seconds=>{
   if(seconds<0){time.textContent='静音';return;}
   const text=String(Math.floor(seconds/60)).padStart(2,'0')+':'+String(seconds%60).padStart(2,'0');
   if(time.textContent!==text) time.textContent=text;
 }, () => stop());
 function updatePlay(){
   unit.classList.toggle('ec-playing',playing);
   const b=$('[data-do="play"]');
   b.setAttribute('aria-pressed',String(playing));
   $('.ec-glass').setAttribute('aria-pressed',String(playing));
   b.firstElementChild.innerHTML=glyph(playing?'pause':'play')+'<b>'+(playing?'暂停':'播放')+'</b>';
 }
 function start(){
   // A silent browser can still run the motor.
   playing=true;
   try { if(!player.play(tracks[index]))time.textContent='静音'; }
   catch { player.pause();time.textContent='静音'; }
   updatePlay();
 }
 function stop(reset=false){ player.pause(reset); playing=false;updatePlay(); }
 function draw(direction=0) {
   const t=tracks[index], record=$('.ec-record');
   if(direction || !record.firstElementChild) record.innerHTML=disc(index);
   for(const key of host.querySelectorAll('[data-channel]')){
     key.setAttribute('aria-pressed', String(Number(key.dataset.channel)===index));
   }
   $('.ec-label small').textContent='CH '+t.code+' / 03';
   $('.ec-label b').textContent=t.title;
   $('.ec-pic').innerHTML=landscape(index);
   $('.ec-lcd').setAttribute('aria-label','进入'+t.title);
   $('.ec-glass').setAttribute('aria-label','播放或暂停 · '+t.name);
   $('.ec-sticker').innerHTML=decal(sticker);
   $('.ec-sticker').hidden=sticker===3;
   unit.dataset.case=skin;
   if(direction)motion?.cancel();
   if(direction&&!simple())motion=record.animate?.([
     {opacity:.12,transform:'translateX('+(Math.sign(direction)*10)+'%) translateY(-3%) rotate(-16deg)'},
     {opacity:1,transform:'translateX(0) translateY(.6%)',offset:.8},
     {transform:'none'}],{duration:265,easing:'cubic-bezier(.18,.82,.27,1)'});
   // Switching again may interrupt a disc change before it finishes.
   motion?.finished?.catch(() => {});
   onChange?.({index,sticker,skin});
 }
 function turn(dir){
    const restart=playing;
    stop(true);index=(index+dir+3)%3;draw(dir);
    if(restart)start();
 }
 function dismiss(restore=true){
   if(!menu)return;
   tray.hidden=true;menu=''; trigger?.setAttribute('aria-expanded','false');
   if(restore)trigger?.focus({preventScroll:true});
 }
 function options(kind,b){
   if(menu===kind){dismiss();return;}
   dismiss(false);menu=kind; trigger=b; b.setAttribute('aria-expanded','true');
   const isArt=kind==='sticker', labels=isArt?stickerNames:faces;
   $('.ec-trayhead strong').textContent=isArt?'机身贴纸':'光碟机外观';
   $('.ec-options').dataset.kind=kind;
   $('.ec-options').innerHTML=labels.map((label,i)=>`<button type="button" data-do="pick" aria-label="${label}" data-index="${i}" aria-pressed="${i===(isArt?sticker:skin)}"><span>${isArt?(i===3?'∅':decal(i)):'<i class="ec-chip chip'+i+'"></i>'}</span>${label}</button>`).join('');
   tray.hidden=false;
   $('.ec-options [aria-pressed="true"]').focus({preventScroll:true});
 }
 function click(e){
   const b=e.target.closest('button[data-do]');
   if(!b||!host.contains(b)){if(!tray.contains(e.target))dismiss(false);return;}
   const k=b.dataset.do;
   if(k==='dismiss')return dismiss();
   if(k==='sticker'||k==='skin')return options(k,b);
   if(k==='pick'){
      if(menu==='sticker')sticker=Number(b.dataset.index);else skin=Number(b.dataset.index);
      draw();dismiss();
      if(trigger?.hidden)$('.ec-key[data-do="sticker"]').focus({preventScroll:true});
      if(trigger.dataset.do==='sticker'&&!simple())$('.ec-sticker').animate?.([{transform:'rotate(10deg) scale(1.18)',opacity:.55},{transform:'rotate(-9deg) scale(.96)',offset:.72},{transform:'rotate(-7deg)'}],{duration:230});
      return;
   }
   dismiss(false);
   if(k==='close'){stop();onClose?.();}
   if(k==='open'){stop();onOpen?.(tracks[index],{index,sticker,skin});}
   if(k==='track' && Number(b.dataset.channel)!==index)turn(Number(b.dataset.channel)-index);
   if(k==='play'||k==='playDisc'){
     if(playing)stop();else start();
   }
 }
 function key(e){
   if(!menu)return;
   if(e.key==='Escape'){e.preventDefault();e.stopPropagation();dismiss();return;}
   if(e.key==='Tab'){
     const items=Array.from(tray.querySelectorAll('button'));
     const i=items.indexOf(document.activeElement);
     if(i<0||(!e.shiftKey&&i===items.length-1)||(e.shiftKey&&i===0)){
       e.preventDefault();items[e.shiftKey?items.length-1:0].focus({preventScroll:true});
     }
   }
 }
 host.addEventListener('click',click);host.addEventListener('keydown',key);
 draw();updatePlay();
 return {stop(){dismiss(false);stop();},destroy(){
   motion?.cancel();player.dispose();host.removeEventListener('click',click);
   host.removeEventListener('keydown',key);host.replaceChildren();
 }};
}
