import assert from 'node:assert/strict';
import {readFile,mkdir,writeFile} from 'node:fs/promises';
import {createHash} from 'node:crypto';
import {createServer} from 'node:http';
import {resolve,sep} from 'node:path';
import {chromium} from 'playwright-core';
const root=resolve('.');
const output=resolve('src/androidTest/assets/fixtures');
const lock=JSON.parse(await readFile('source-lock.json','utf8'));
const meta=resolve('../../app/src/test/resources/rest-home/masters');
const sha=bytes=>createHash('sha1').update('blob '+bytes.length+'\0').update(bytes).digest('hex');
const sources={};
for(const [path,digest] of Object.entries(lock.assets)){
  const bytes=await readFile(resolve('masters',path));assert.equal(sha(bytes),digest,path);sources[path]=bytes.toString('utf8');
}
for(const [path,digest] of Object.entries(lock.webReference))assert.equal(sha(await readFile(resolve('reference/web',path))),digest,path);
const json=async p=>JSON.parse(await readFile(resolve(meta,p),'utf8'));
const room=await json('rooms/living.json'),bodies=await json('creatures/index.json'),defs=await json('creatures/appearance.json');
const server=createServer(async(req,res)=>{
  try{
    const path=new URL(req.url,'http://localhost').pathname;
    if(path==='/'){res.setHeader('Content-Type','text/html');res.end('<!doctype html><meta charset="utf-8"><body>reference only</body>');return}
    const file=resolve(root,'.'+path);assert.ok(file.startsWith(resolve(root,'reference/web')+sep));
    res.setHeader('Content-Type','text/javascript');res.end(await readFile(file));
  }catch{res.writeHead(404).end()}
});
await new Promise(r=>server.listen(0,'127.0.0.1',r));let browser;
try{
  browser=await chromium.launch({executablePath:process.env.COAST_CHROME||'/usr/bin/google-chrome',headless:true});
  const page=await browser.newPage({viewport:{width:720,height:684},deviceScaleFactor:1});
  await page.goto('http://127.0.0.1:'+server.address().port);
  const result=await page.evaluate(async ({sources,room,bodies,defs,version})=>{
    const {roomPaintPlan,prepareStaticSvg}=await import('/reference/web/static-room.js');
    const {defaultRoomLayout}=await import('/reference/web/master-catalog.js');
    const {creatureSvg}=await import('/reference/web/creature-paint.js');
    const {normalizeAppearance}=await import('/reference/web/appearance-library.js');
    const asset=path=>({path,url:'/public/assets/rest-home/masters/'+path});
    const animals=new Map(bodies.bodies.filter(b=>['cat','penguin'].includes(b.id)).map(b=>[b.id,{id:b.id,viewBox:b.viewBox.split(/\s+/).map(Number),rig:b.config,appearance:defs.bodies[b.id],asset:asset(b.file)}]));
    const catalog={version,animals,roomMap:new Map([['living',{...room,environmentAsset:asset(room.environment),overlayAsset:asset(room.overlay)}]]),furniture:new Map(room.assets.map(a=>[a.id,{...a,asset:asset(a.file)}]))};
    const model={...normalizeAppearance(defs.bodies,{bodyId:'penguin',palette:'blue',variant:'rockhopper',colors:{eye:'#7d376d'},neck:'scarf',neckColor:'#b53645',glasses:'round',glassesColor:'#227b8d'}),id:'test-model',name:'Validation model',assetVersion:version};
    const human={...normalizeAppearance(defs.bodies,{bodyId:'cat',palette:defs.bodies.cat.defaultPalette,colors:{fur:'#e5d5aa'},glasses:'square',glassesColor:'#7952aa'}),id:'test-human',name:'Validation human',assetVersion:version};
    const household={version:1,revision:1,appearances:[model,human],bindings:{model:model.id,human:human.id},humanEnabled:true};
    const scene=roomPaintPlan(catalog,'living',defaultRoomLayout(catalog,'living').filter(i=>['living-sofa','living-nest'].includes(i.assetId)),household);
    const accessories=JSON.parse(sources['accessories/index.json']);
    const layers=[],canvas=document.createElement('canvas');canvas.width=720;canvas.height=684;
    const ctx=canvas.getContext('2d');ctx.fillStyle='#fff';ctx.fillRect(0,0,720,684);
    async function image(raw,w,h){
      const img=new Image();const url=URL.createObjectURL(new Blob([raw],{type:'image/svg+xml'}));
      try{img.src=url;await img.decode();const c=document.createElement('canvas');c.width=w;c.height=h;c.getContext('2d').drawImage(img,0,0,w,h);return c}finally{URL.revokeObjectURL(url)}
    }
    let unfiltered=null,overlayDirect=null,overlayStats=null;
    for(const layer of scene.paint){
      const input=layer.role?creatureSvg(sources[layer.asset.path],{id:layer.body.id,config:layer.body.rig},defs.bodies,accessories,layer.appearance,layer.pose,{reducedMotion:true}):sources[layer.asset.path];
      const part=layer.role?'whole':layer.part;
      const reference=prepareStaticSvg(input,part);
      const w=layer.width*1.8,h=layer.height*1.8,x=layer.x*1.8,y=layer.y*1.8,width=Math.max(1,Math.round(w)),height=Math.max(1,Math.round(h));
      const c=await image(reference,width,height);
      if(layer.mirror)throw Error('unexpected mirror in selected canonical default placements');
      ctx.drawImage(c,x,y,w,h);
      if(!layers.length){
        const svg=new DOMParser().parseFromString(reference,'image/svg+xml');
        for(const e of svg.querySelectorAll('*'))e.removeAttribute('filter');
        for(const style of svg.querySelectorAll('style'))style.textContent=style.textContent.replace(/filter\s*:[^;}]+;?/g,'');
        unfiltered=(await image(new XMLSerializer().serializeToString(svg),width,height)).toDataURL('image/png').split(',')[1];
      }
      if(layer.id==='overlay'){
        if(layer.asset.path!==room.overlay||input!==sources[room.overlay]||part!=='whole'||x!==0||y!==0||width!==720||height!==684)throw Error('overlay source/coordinates mismatch');
        const doc=new DOMParser().parseFromString(reference,'image/svg+xml'),svg=doc.documentElement;
        const natural=new Image(),url=URL.createObjectURL(new Blob([reference],{type:'image/svg+xml'}));natural.src=url;await natural.decode();
        const naturalSize=natural.naturalWidth+'x'+natural.naturalHeight;URL.revokeObjectURL(url);
        svg.setAttribute('width',width);svg.setAttribute('height',height);
        const explicit=await image(new XMLSerializer().serializeToString(svg),width,height);
        const direct=document.createElement('canvas');direct.width=width;direct.height=height;
        const dc=direct.getContext('2d'),box=svg.getAttribute('viewBox').split(/\s+/).map(Number);
        dc.scale(width/box[2],height/box[3]);dc.translate(-box[0],-box[1]);
        const dots=[...svg.querySelectorAll('circle')];if(dots.length!==6)throw Error('overlay expected six original circles');
        for(const dot of dots){
          const fill=dot.closest('[fill]')?.getAttribute('fill');if(!/^#[a-f0-9]{6}$/i.test(fill))throw Error('unsupported original circle fill');
          dc.fillStyle=fill;dc.beginPath();dc.arc(...['cx','cy','r'].map(k=>Number(dot.getAttribute(k))),0,2*Math.PI);dc.fill();
        }
        const rgba=canvas=>canvas.getContext('2d').getImageData(0,0,width,height).data;
        const baseline=rgba(c),ex=rgba(explicit),arcs=rgba(direct);
        let explicitDiff=0,directDiff=0,active=0,mass=0;
        for(let i=0;i<baseline.length;i++){if(baseline[i]!==ex[i])explicitDiff++;if(baseline[i]!==arcs[i])directDiff++;if(i%4===3){if(baseline[i]>=8)active++;mass+=baseline[i];}}
        if(explicitDiff||directDiff)throw Error('overlay independent browser reference differs: explicit='+explicitDiff+' direct='+directDiff);
        overlayStats={naturalSize,explicitDiff,directDiff,active,mass,dots:dots.length};
        overlayDirect=direct.toDataURL('image/png').split(',')[1];
      }
      layers.push({id:layer.id,part,x,y,w,h,width,height,input,png:c.toDataURL('image/png').split(',')[1]});
    }
    return {layers,unfiltered,overlayDirect,overlayStats,room:canvas.toDataURL('image/png').split(',')[1]};
  },{sources,room,bodies,defs,version:lock.masterCommit});
  assert.equal(result.layers.filter(l=>l.id.startsWith('actor:')).length,2);
  assert.equal(result.layers.length,8);
  await mkdir(output,{recursive:true});
  const manifest={layers:[]};
  for(const [i,{input,png,...layer}] of result.layers.entries()){
    await writeFile(resolve(output,i+'.svg'),input);await writeFile(resolve(output,i+'.png'),Buffer.from(png,'base64'));manifest.layers.push(layer);
  }
  await writeFile(resolve(output,'room.png'),Buffer.from(result.room,'base64'));await writeFile(resolve(output,'unfiltered.png'),Buffer.from(result.unfiltered,'base64'));
  assert.ok(result.overlayDirect&&result.overlayStats);
  await writeFile(resolve(output,'overlay-direct.png'),Buffer.from(result.overlayDirect,'base64'));
  console.log('ORIGINAL_ART_OVERLAY_BROWSER '+JSON.stringify(result.overlayStats));
  await writeFile(resolve(output,'manifest.json'),JSON.stringify(manifest));
  console.log('ORIGINAL_ART_BROWSER_REFERENCE chrome='+browser.version()+' dimensions=720x684 layers='+result.layers.length+' originalBlobs='+Object.keys(lock.assets).length+' referenceSourceBlobs='+Object.keys(lock.webReference).length+' no external screenshot upload');
}finally{await browser?.close();await new Promise(r=>server.close(r))}
