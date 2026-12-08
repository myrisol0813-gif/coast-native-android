import { MASTER_ROOT,ACTOR_IDS,buildRoomScene } from './master-catalog.js';
import {definitions} from './appearance-library.js';
import {creatureSvg} from './creature-paint.js';

const NS='http://www.w3.org/2000/svg';
// Isolated SVG image documents preserve local IDs, gradients and filters.
// Only the runtime copy is frozen; the authored source files stay byte-exact.
export function prepareStaticSvg(source,part='whole'){
  const doc=new DOMParser().parseFromString(source,'image/svg+xml'),svg=doc.documentElement;
  if(svg.localName!=='svg'||svg.namespaceURI!==NS||doc.querySelector('parsererror,script,foreignObject,animate,animateTransform,animateMotion,set'))throw Error('母版 SVG 无法安全显示');
  if(!['whole','back','front'].includes(part))throw Error('未知家具图层');
  for(const el of [svg,...svg.querySelectorAll('*')])for(const attr of el.attributes){
    if(/^on/i.test(attr.name)||(['href','src'].includes(attr.localName)&&!attr.value.startsWith('#')))throw Error('母版包含外部动作');
  }
  for(const match of source.matchAll(/url\(([^)]+)\)/gi))if(!match[1].trim().replace(/^['"]|['"]$/g,'').startsWith('#'))throw Error('母版包含外部资源');
  if(/@import\b/i.test(source))throw Error('母版包含外部样式');
  if(part!=='whole'){
    const groups=[...svg.querySelectorAll('[data-part]')];
    if(!groups.some(n=>n.getAttribute('data-part')===part))throw Error('家具遮挡层缺失');
    for(const n of groups)if(n.getAttribute('data-part')!==part)n.remove();
  }
  const still=doc.createElementNS(NS,'style');
  still.textContent='*{animation:none!important;transition:none!important}';
  svg.append(still);
  return new XMLSerializer().serializeToString(svg);
}
// Presentation slots from the approved workshop's previewOccupants and
// sceneLayers. They do not describe a real rest cycle or an actor action.
const preferredSlots={living:['living-nest','living-sofa'],study:['study-chair','study-cushion'],bedroom:['bedroom-bed','bedroom-nest']};
const OCCUPANT_HEIGHT=118;
export function roomPaintPlan(catalog,roomId,layout,household=null){
  const scene=buildRoomScene(catalog,roomId,layout);
  const full={x:0,y:0,width:scene.width,height:scene.height,mirror:false};
  const slots=scene.layers.flatMap(layer=>layer.anchors.map(anchor=>({layer,anchor})));
  const prefer=preferredSlots[roomId],rank=id=>prefer.includes(id)?prefer.indexOf(id):100;
  slots.sort((a,b)=>rank(a.layer.assetId)-rank(b.layer.assetId));
  const occupants=new Map();
  if(household)for(const role of ACTOR_IDS){
    if(role==='human'&&!household.humanEnabled)continue;
    const slot=slots.shift();if(!slot)continue;
    const {layer,anchor}=slot,appearance=household.appearances.find(a=>a.id===household.bindings[role]);
    const body=catalog.animals.get(appearance?.bodyId);
    if(!body)throw Error('已绑定的动物母版缺失');
    const height=OCCUPANT_HEIGHT*(anchor.scale??1)*layer.scale,width=height*body.viewBox[2]/body.viewBox[3];
    const actor={id:'actor:'+role,role,instanceId:layer.id,anchorId:anchor.id,pose:anchor.action,appearance,body,asset:body.asset,part:'actor',x:anchor.world[0]-width/2,y:anchor.world[1]-height*.84,width,height,mirror:false};
    if(!occupants.has(layer.id))occupants.set(layer.id,[]);
    occupants.get(layer.id).push(actor);
  }
  return {...scene,paint:[
    {...full,asset:scene.environment,id:'environment',part:'whole'},
    ...scene.layers.flatMap(layer=>[{...layer,part:layer.front?'back':'whole'},...(occupants.get(layer.id)||[]),...(layer.front?[{...layer,part:'front'}]:[])]),
    ...(scene.overlay?[{...full,asset:scene.overlay,id:'overlay',part:'whole'}]:[])
  ]};
}
export function createStaticRoom(host,{fetcher=fetch}={}){
  let controller=null,urls=new Set();
  function dispose(){
    controller?.abort();controller=null;
    host.replaceChildren();
    for(const url of urls)URL.revokeObjectURL(url);
    urls.clear();delete host.dataset.room;delete host.dataset.ready;
  }
  async function render(catalog,roomId,layout,household=null){
    dispose();
    const run=new AbortController();controller=run;
    const {signal}=run,scene=roomPaintPlan(catalog,roomId,layout,household),defs=definitions(catalog);
    host.style.aspectRatio=scene.width+'/'+scene.height;
    host.dataset.room=roomId;host.dataset.ready='loading';
    const sources=new Map();
    const read=asset=>{
      if(!asset.url.startsWith(MASTER_ROOT))throw Error('未知母版路径');
      if(!sources.has(asset.url))sources.set(asset.url,fetcher(asset.url,{signal,credentials:'same-origin',cache:'no-store'}).then(r=>{if(!r.ok)throw Error('母版读取失败');return r.text()}));
      return sources.get(asset.url);
    };
    try{
      const nodes=await Promise.all(scene.paint.map(async layer=>{
        const source=await read(layer.asset);
        if(signal.aborted)return null;
        const svg=layer.role?prepareStaticSvg(creatureSvg(source,{id:layer.body.id,config:layer.body.rig},defs,catalog.accessories,layer.appearance,layer.pose,{reducedMotion:true,badges:catalog.badges})):prepareStaticSvg(source,layer.part);
        const url=URL.createObjectURL(new Blob([svg],{type:'image/svg+xml'}));
        urls.add(url);
        const img=host.ownerDocument.createElement('img');
        img.dataset.layer=layer.id;img.dataset.part=layer.part;img.dataset.asset=layer.asset.path;img.alt='';img.draggable=false;
        if(layer.role)Object.assign(img.dataset,{actor:layer.role,instanceId:layer.instanceId,anchorId:layer.anchorId,appearanceId:layer.appearance.id,body:layer.body.id,pose:layer.pose});
        Object.assign(img.style,{left:layer.x/scene.width*100+'%',top:layer.y/scene.height*100+'%',width:layer.width/scene.width*100+'%',height:layer.height/scene.height*100+'%',transform:layer.mirror?'scaleX(-1)':'none'});
        img.src=url;await img.decode();
        return img;
      }));
      if(signal.aborted||controller!==run)return false;
      host.replaceChildren(...nodes);host.dataset.ready='true';return true;
    }catch(error){
      if(signal.aborted||controller!==run)return false;
      dispose();host.dataset.ready='error';throw error;
    }
  }
  return {render,dispose};
}
