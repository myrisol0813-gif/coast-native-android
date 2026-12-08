import assert from 'node:assert/strict';
import {readFile,mkdir,writeFile} from 'node:fs/promises';
import {createHash} from 'node:crypto';
import {createServer} from 'node:http';
import {resolve,sep} from 'node:path';
import {chromium} from 'playwright-core';
const root=resolve('.');
const masters=resolve('../../app/src/main/assets/rest-home/masters');
const output=resolve('../../app/src/androidTest/assets/rest-home-product');
const lock=JSON.parse(await readFile(resolve(masters,'source-lock.json'),'utf8'));
const sha=bytes=>createHash('sha1').update('blob '+bytes.length+'\0').update(bytes).digest('hex');
const sources={};
for(const [path,digest] of Object.entries(lock.files)){
  const bytes=await readFile(resolve(masters,path));assert.equal(sha(bytes),digest,path);sources[path]=bytes.toString('utf8');
}
assert.equal(Object.keys(sources).length,69);assert.ok(!('accessories/badges.json' in sources));
for(const [path,digest] of Object.entries({'creature-paint.js':'9479f45e1c0aa8e28dd61bbde9c885aa96898ef3','appearance-library.js':'10269bbde6883655ebb606dfccd436da5b157a97','master-catalog.js':'cd50ef271cfb665193ed915486220fa61b7d751c','static-room.js':'dd2ecee0a2e42531e8eac48da8fd5e3edd86a6d1'}))assert.equal(sha(await readFile(resolve('reference/web',path))),digest,path);
const server=createServer(async(req,res)=>{
  try{const path=new URL(req.url,'http://localhost').pathname;
    if(path==='/'){res.setHeader('Content-Type','text/html');res.end('<!doctype html><meta charset="utf-8"><body>reference only</body>');return}
    const file=resolve(root,'.'+path);assert.ok(file.startsWith(resolve(root,'reference/web')+sep));
    res.setHeader('Content-Type','text/javascript');res.end(await readFile(file));
  }catch{res.writeHead(404).end()}
});
await new Promise(r=>server.listen(0,'127.0.0.1',r));let browser;
try{
  browser=await chromium.launch({executablePath:process.env.COAST_CHROME||'/usr/bin/google-chrome',headless:true});
  const page=await browser.newPage({viewport:{width:720,height:1280},deviceScaleFactor:1});
  await page.goto('http://127.0.0.1:'+server.address().port);
  const result=await page.evaluate(async({sources,version})=>{
    const {roomPaintPlan,prepareStaticSvg}=await import('/reference/web/static-room.js');
    const {defaultRoomLayout}=await import('/reference/web/master-catalog.js');
    const {creatureSvg}=await import('/reference/web/creature-paint.js');
    const {normalizeAppearance}=await import('/reference/web/appearance-library.js');
    const json=p=>JSON.parse(sources[p]),asset=path=>({path,url:'/public/assets/rest-home/masters/'+path});
    const defs=json('creatures/appearance.json'),bodies=json('creatures/index.json'),rooms=['living','study','bedroom'].map(id=>json('rooms/'+id+'.json'));
    const animals=new Map(bodies.bodies.map(b=>[b.id,{id:b.id,viewBox:b.viewBox.split(/\s+/).map(Number),rig:b.config,appearance:defs.bodies[b.id],asset:asset(b.file)}]));
    const catalog={version,animals,roomMap:new Map(rooms.map(r=>[r.id,{...r,environmentAsset:asset(r.environment),overlayAsset:r.overlay?asset(r.overlay):null}])),furniture:new Map(rooms.flatMap(r=>r.assets).map(a=>[a.id,{...a,asset:asset(a.file)}]))};
    const model={...normalizeAppearance(defs.bodies,{bodyId:'penguin',palette:'blue',variant:'rockhopper',colors:{eye:'#7d376d'},neck:'scarf',neckColor:'#b53645',glasses:'round',glassesColor:'#227b8d'}),id:'test-model',name:'Validation model',assetVersion:version};
    const human={...normalizeAppearance(defs.bodies,{bodyId:'cat',palette:defs.bodies.cat.defaultPalette,colors:{fur:'#e5d5aa'},glasses:'square',glassesColor:'#7952aa'}),variant:null,id:'test-human',name:'Validation human',assetVersion:version};
    const household={version:1,revision:1,appearances:[model,human],bindings:{model:model.id,human:human.id},humanEnabled:true};
    const accessories=json('accessories/index.json'),results=[];
    async function image(raw,w,h){
      const img=new Image(),url=URL.createObjectURL(new Blob([raw],{type:'image/svg+xml'}));
      try{img.src=url;await img.decode();const c=document.createElement('canvas');c.width=w;c.height=h;c.getContext('2d').drawImage(img,0,0,w,h);return c}finally{URL.revokeObjectURL(url)}
    }
    for(const room of rooms){
      const scene=roomPaintPlan(catalog,room.id,defaultRoomLayout(catalog,room.id),household);
      const scale=720/scene.width,canvas=document.createElement('canvas');canvas.width=720;canvas.height=Math.round(scene.height*scale);
      const ctx=canvas.getContext('2d');ctx.fillStyle='#fff';ctx.fillRect(0,0,canvas.width,canvas.height);
      const layers=[];let unfiltered=null;
      for(const layer of scene.paint){
        const source=sources[layer.asset.path];
        const input=layer.role?creatureSvg(source,{id:layer.body.id,config:layer.body.rig},defs.bodies,accessories,layer.appearance,layer.pose,{reducedMotion:true}):source;
        const part=layer.role?'whole':layer.part,reference=prepareStaticSvg(input,part);
        const x=layer.x*scale,y=layer.y*scale,w=layer.width*scale,h=layer.height*scale,width=Math.max(1,Math.round(w)),height=Math.max(1,Math.round(h));
        const c=await image(reference,width,height);
        ctx.save();if(layer.mirror){ctx.translate(x+w,y);ctx.scale(-1,1);ctx.drawImage(c,0,0,w,h)}else ctx.drawImage(c,x,y,w,h);ctx.restore();
        if(!layers.length){
          const svg=new DOMParser().parseFromString(reference,'image/svg+xml');
          for(const e of svg.querySelectorAll('*'))e.removeAttribute('filter');
          for(const style of svg.querySelectorAll('style'))style.textContent=style.textContent.replace(/filter\s*:[^;}]+;?/g,'');
          unfiltered=(await image(new XMLSerializer().serializeToString(svg),width,height)).toDataURL('image/png').split(',')[1];
        }
        layers.push({id:layer.id,part,path:layer.asset.path,x:layer.x,y:layer.y,w:layer.width,h:layer.height,width,height,mirror:layer.mirror===true,role:layer.role??null,anchor:layer.anchorId??null,png:c.toDataURL('image/png').split(',')[1]});
      }
      if(layers.filter(l=>l.role).length!==2)throw Error('missing bound roles');
      results.push({id:room.id,width:canvas.width,height:canvas.height,layers,unfiltered,room:canvas.toDataURL('image/png').split(',')[1]});
    }
    return {household,rooms:results};
  },{sources,version:lock.source_commit});
  await mkdir(output,{recursive:true});await writeFile(resolve(output,'household.json'),JSON.stringify(result.household));
  for(const {id,width,height,layers,room,unfiltered} of result.rooms){
    const d=resolve(output,id);await mkdir(d,{recursive:true});const manifest=[];
    for(const [i,{png,...layer}] of layers.entries()){await writeFile(resolve(d,i+'.png'),Buffer.from(png,'base64'));manifest.push(layer)}
    await writeFile(resolve(d,'room.png'),Buffer.from(room,'base64'));await writeFile(resolve(d,'unfiltered.png'),Buffer.from(unfiltered,'base64'));
    await writeFile(resolve(d,'manifest.json'),JSON.stringify({width,height,layers:manifest}));
    console.log('PRODUCT_REST_HOME_BROWSER room='+id+' layers='+layers.length+' actors=2 width='+width+' height='+height+' chrome='+browser.version());
  }
}finally{await browser?.close();await new Promise(r=>server.close(r))}
