// Owner-approved asset catalog. Keep exact vector masters in the resource directory;
// this module maps stable identifiers to versioned files and logical coordinates.
// It neither invents pet state nor runs animation or model requests.
export const MASTER_VERSION='0cb061bd5f5a75b4e40a5bba2b4a1c9d680f1727';
export const MASTER_ROOT='/public/assets/rest-home/masters/';
export const ROOM_IDS=Object.freeze(['living','study','bedroom']);
export const ACTOR_IDS=Object.freeze(['model','human']);
const fail=(message)=>{throw new Error(message);};
const need=(condition,message)=>condition||fail(message);
const unique=(items)=>new Map(items.map(item=>[item.id,item]));
const exactId=(v)=>typeof v==='string'&&/^[A-Za-z0-9_-]{1,100}$/.test(v);
const finite=(v)=>typeof v==='number'&&Number.isFinite(v);
const dimensions=(v)=>typeof v==='string'?v.trim().split(/\s+/).map(Number):[];
export function createMasterCatalog({lock,creatures,appearance,rooms,extras,mounts,interaction,accessories,badges,presets,anchors}){
  need(lock?.source_commit===MASTER_VERSION,'母版版本不匹配');
  const files=lock.files;
  const file=(path)=>{need(typeof path==='string'&&Object.hasOwn(files,path),'缺少母版资源：'+path);return {path,url:MASTER_ROOT+path,blob:files[path]};};
  const bodies=unique(creatures.bodies);need(bodies.size===16&&creatures.bodies.length===16&&!bodies.has('fish')&&!bodies.has('whale'),'动物母版不完整');
  const animals=new Map();
  for(const [id,body] of bodies){
    const view=dimensions(body.viewBox),app=appearance.bodies[id];
    need(exactId(id)&&view.length===4&&view.every(finite)&&view[2]>0&&view[3]>0&&app?.id===id,'动物坐标或外观缺失：'+id);
    need(Object.hasOwn(app.palettes,app.defaultPalette),'默认色板缺失：'+id);
    need(creatures.actions.every(a=>app.actions.includes(a)),'动作能力缺失：'+id);
    need(Object.hasOwn(mounts.mounts,id),'持物能力未声明：'+id);
    animals.set(id,Object.freeze({id,name:body.name,viewBox:view,rig:body.config,asset:file(body.file),appearance:app,propMount:mounts.mounts[id],actions:[...app.actions]}));
  }
  const roomMap=new Map(),furniture=new Map();
  function addFurniture(a){
    // Extra furniture has a local viewBox, not a room placement. Do not
    // invent a default position; the room editor supplies the instance later.
    const box=a.box??a.viewBox;
    need(exactId(a.id)&&!furniture.has(a.id)&&Array.isArray(box)&&box.length===4&&box.every(finite)&&box[2]>0&&box[3]>0,'家具坐标或标识冲突：'+a.id);
    furniture.set(a.id,Object.freeze({...a,box,asset:file(a.file)}));
  }
  for(const room of rooms){
    need(ROOM_IDS.includes(room.id)&&!roomMap.has(room.id)&&finite(room.width)&&finite(room.height)&&room.width>0&&room.height>0,'房间尺寸无效');
    const assets=unique(room.assets);
    need(assets.size===room.assets.length&&room.order.length===assets.size&&new Set(room.order).size===assets.size&&room.order.every(id=>assets.has(id)),'房间图层顺序无效');
    for(const a of room.assets)addFurniture(a);
    roomMap.set(room.id,Object.freeze({...room,environmentAsset:file(room.environment),overlayAsset:room.overlay?file(room.overlay):null}));
  }
  for(const extra of extras)for(const a of extra.assets)addFurniture(a);
  need(roomMap.size===3&&furniture.size===55,'正式房间或家具数量不一致');
  const props=new Map(mounts.props.map(a=>[a.id,{...a,asset:file(a.file)}]));need(props.size===5,'持物母版不完整');
  const interactions=new Map(Object.entries(interaction.assets).map(([id,path])=>[id,file('interaction/'+path)]));need(interactions.size===13,'互动母版不完整');
  return Object.freeze({version:MASTER_VERSION,animals,roomMap,furniture,props,interactions,accessories,badges,presets,anchors});
}
// Instance identity is independent of asset identity; the default instances are
// deterministic within each room. The scene plan preserves origin, z-order,
// local dimensions, mirror/scale and unmodified anchor evidence.
export function defaultRoomLayout(catalog,roomId){
  const room=catalog.roomMap.get(roomId);need(room,'未知房间');
  return room.order.map(id=>{const a=catalog.furniture.get(id),p=a.defaultPlacement;
    return {id:roomId+':'+id,assetId:id,assetVersion:catalog.version,x:p.x,y:p.y,scale:p.scale,mirror:p.mirror,visible:p.visible};});
}
export function buildRoomScene(catalog,roomId,layout=defaultRoomLayout(catalog,roomId)){
  const room=catalog.roomMap.get(roomId);need(room,'未知房间');
  const ids=new Set(),layers=[];
  for(const item of layout){
    const a=catalog.furniture.get(item.assetId);need(a&&item.assetVersion===catalog.version,'家具母版不存在或版本不匹配');
    need(typeof item.id==='string'&&item.id.length>0&&item.id.length<=160&&!ids.has(item.id),'家具实例 ID 冲突');ids.add(item.id);
    need([item.x,item.y,item.scale].every(finite)&&item.scale>0&&typeof item.mirror==='boolean'&&typeof item.visible==='boolean','家具变换无效');
    if(!item.visible)continue;
    const width=a.box[2]*item.scale,height=a.box[3]*item.scale;
    need([width,height].every(finite),'家具变换超出可绘制范围');
    const point=(x,y)=>{const p=[item.x+(item.mirror?a.box[2]-x:x)*item.scale,item.y+y*item.scale];need(p.every(finite),'家具锚点超出可绘制范围');return p;};
    layers.push({...item,asset:a.asset,width,height,front:a.hasFront===true,anchors:(a.anchors||[]).map(anchor=>({...anchor,world:point(anchor.x,anchor.y)}))});
  }
  return {roomId,width:room.width,height:room.height,environment:room.environmentAsset,layers,overlay:room.overlayAsset};
}
// Appearance references do not carry actor identity, cycles, or duplicate SVG.
export function validateAppearance(catalog,config){
  const body=catalog.animals.get(config?.bodyId);
  need(body&&config.assetVersion===catalog.version,'形象母版缺失或版本不匹配');
  need(exactId(config.id)&&typeof config.name==='string'&&config.name.trim().length>0,'形象标识或名称无效');
  need(Object.hasOwn(body.appearance.palettes,config.palette),'未知配色');
  if(body.appearance.variants)need(Object.hasOwn(body.appearance.variants,config.variant),'未知花纹');
  else need(config.variant==null,'该形象没有独立花纹');
  return body;
}
export async function loadMasterCatalog(fetcher=fetch){
  const json=async(path)=>{const response=await fetcher(MASTER_ROOT+path);need(response.ok,'母版读取失败：'+path);return response.json();};
  const [lock,creatures,appearance,...rest]=await Promise.all(['source-lock.json','creatures/index.json','creatures/appearance.json',...ROOM_IDS.map(id=>'rooms/'+id+'.json'),'extras/afternoon.json','extras/stationery.json','props/mounts.json','interaction/manifest.json','accessories/index.json','accessories/badges.json','color-presets.json','props/anchors.json'].map(json));
  return createMasterCatalog({lock,creatures,appearance,rooms:rest.slice(0,3),extras:rest.slice(3,5),mounts:rest[5],interaction:rest[6],accessories:rest[7],badges:rest[8],presets:rest[9],anchors:rest[10]});
}
