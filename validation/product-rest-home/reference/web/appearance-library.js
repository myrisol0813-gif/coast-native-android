import {ACTOR_IDS,validateAppearance} from './master-catalog.js';
// Approved presentation defaults and validation. This document contains
// appearance references only; it is never a cycle, action, event or model receipt.
export const REST_HOME_DOCUMENT_BYTES=1700000;
export const REST_HOME_ARCHIVE_ID='rest-home-owner';
export const ACTIONS=Object.freeze(['idle','cling','cheer','sad','sit','sleep']);
export const GLASSES=Object.freeze(['none','round','square','sun','mono']);
export const NECK=Object.freeze(['none','tie','bow','scarf']);
const hex=v=>typeof v==='string'&&/^#[0-9a-f]{6}$/i.test(v);
const own=(o,k)=>!!o&&Object.hasOwn(o,k);
function check(ok,why){if(!ok)throw Error(why)}
export function newAppearance(defs,bodyId){
  check(own(defs,bodyId),'unknown creature');
  return {bodyId,...(defs[bodyId].variants?{variant:defs[bodyId].defaultVariant}:{}),palette:defs[bodyId].defaultPalette,colors:{},glasses:'none',neck:'none',glassesColor:'#b69b65',neckColor:'#768ba6',horn:true,hat:true,tongue:true,maneStreaks:true,badge:'none',badgeMode:'original',badgePlace:'chest',badgeColor:'#caa05f',badgeX:0,badgeY:0,badgeSize:100};
}
export function normalizeAppearance(defs,input){
  const base=newAppearance(defs,input?.bodyId),def=defs[base.bodyId];
  const palette=input.palette??base.palette;const variant=input.variant??base.variant;if(def.variants)check(own(def.variants,variant),'unknown variant');
  check(own(def.palettes,palette),'unknown palette');
  const colors={};for(const [k,v] of Object.entries(input.colors??{}).sort(([a],[b])=>a<b?-1:a>b?1:0)){check(own(def.slots,k)&&hex(v),'invalid creature color slot');colors[k]=v.toLowerCase()}
  const glasses=input.glasses??base.glasses,neck=input.neck??base.neck;
  check(GLASSES.includes(glasses)&&NECK.includes(neck),'invalid accessory');
  check(def.neck||neck==='none','body does not support neckwear');
  const glassesColor=input.glassesColor??base.glassesColor,neckColor=input.neckColor??base.neckColor;
  check(hex(glassesColor)&&hex(neckColor),'invalid accessory color');
  for(const k of ['horn','hat','tongue','maneStreaks'])check(input[k]===undefined||typeof input[k]==='boolean','invalid accessory flag');
  const badge=input.badge??'none',badgeMode=input.badgeMode??'original',badgePlace=input.badgePlace??'chest',badgeColor=input.badgeColor??'#caa05f',badgeX=input.badgeX??0,badgeY=input.badgeY??0,badgeSize=input.badgeSize??100;
  check(['none','gpt','claude','deepseek','gemini','grok'].includes(badge)&&['original','custom'].includes(badgeMode)&&['head','chest'].includes(badgePlace)&&hex(badgeColor),'invalid badge');
  check([badgeX,badgeY].every(v=>Number.isFinite(v)&&Math.abs(v)<=100)&&Number.isFinite(badgeSize)&&badgeSize>=30&&badgeSize<=200,'invalid badge adjustment');
  return {...base,...(def.variants?{variant}:{}),palette,colors,glasses,neck,glassesColor,neckColor,horn:input.horn??true,hat:input.hat??true,tongue:input.tongue??true,maneStreaks:input.maneStreaks??true,badge,badgeMode,badgePlace,badgeColor,badgeX,badgeY,badgeSize};
}

export function poseColors(def,appearance){return {...def.palettes[appearance.palette],...appearance.colors}}
export const definitions=catalog=>Object.fromEntries([...catalog.animals].map(([id,a])=>[id,a.appearance]));
export function namedAppearance(catalog,id,name,bodyId){
  return normalizeNamed(catalog,{...newAppearance(definitions(catalog),bodyId),id,name,assetVersion:catalog.version});
}
export function normalizeNamed(catalog,input){
  validateAppearance(catalog,input);
  const a=normalizeAppearance(definitions(catalog),input);
  const value={...a,glassesColor:a.glassesColor.toLowerCase(),neckColor:a.neckColor.toLowerCase(),badgeColor:a.badgeColor.toLowerCase(),variant:a.variant??null,id:input.id,name:input.name,assetVersion:input.assetVersion};
  check(typeof value.name==='string'&&value.name.length<=120,'形象名称最多 120 字符');
  validateAppearance(catalog,value);
  return value;
}
export function validateHousehold(catalog,doc){
  check(doc&&Object.keys(doc).length===5&&['version','revision','appearances','bindings','humanEnabled'].every(k=>own(doc,k)),'形象库包含未知字段');
  check(doc?.version===1&&Number.isInteger(doc.revision)&&doc.revision>=1&&doc.revision<2147483647&&typeof doc.humanEnabled==='boolean'&&Array.isArray(doc.appearances)&&doc.bindings&&Object.keys(doc.bindings).length===2&&ACTOR_IDS.every(k=>own(doc.bindings,k)),'形象库无效');
  const appearances=doc.appearances.map(a=>{const clean=normalizeNamed(catalog,a);check(Object.keys(a).every(k=>own(clean,k)),'形象包含未知字段');return clean;});
  check(new Set(appearances.map(a=>a.id)).size===appearances.length&&ACTOR_IDS.every(k=>appearances.some(a=>a.id===doc.bindings[k])),'形象引用或身份绑定无效');
  const result={version:1,revision:doc.revision,appearances,bindings:Object.fromEntries(ACTOR_IDS.map(k=>[k,doc.bindings[k]])),humanEnabled:doc.humanEnabled};
  if(new TextEncoder().encode(JSON.stringify(result)).length>REST_HOME_DOCUMENT_BYTES)throw Object.assign(Error('形象库超过 1,700,000 UTF-8 字节'),{status:413});return result;
}
export function initialHousehold(catalog,model,human){
  return validateHousehold(catalog,{version:1,revision:1,appearances:[model,human],bindings:{model:model.id,human:human.id},humanEnabled:false});
}
export function editHousehold(catalog,doc,expectedRevision,edit){
  const current=validateHousehold(catalog,doc);
  check(current.revision===expectedRevision,'形象已更新');
  let next=current;
  const has=id=>current.appearances.some(a=>a.id===id);
  if(edit.kind==='put'){
    const a=normalizeNamed(catalog,edit.appearance);
    next={...current,appearances:has(a.id)?current.appearances.map(x=>x.id===a.id?a:x):[...current.appearances,a]};
  }else if(edit.kind==='copy'){
    const a=current.appearances.find(x=>x.id===edit.sourceId);check(a&&!has(edit.newId),'形象 ID 冲突或不存在');
    next={...current,appearances:[...current.appearances,{...a,id:edit.newId,name:edit.name}]};
  }else if(edit.kind==='bind'){
    check(ACTOR_IDS.includes(edit.role)&&has(edit.appearanceId),'形象绑定无效');
    next={...current,bindings:{...current.bindings,[edit.role]:edit.appearanceId}};
  }else if(edit.kind==='delete'){
    check(has(edit.id),'形象不存在');
    const affected=ACTOR_IDS.filter(k=>current.bindings[k]===edit.id),replacements=edit.replacements||{};
    check(Object.keys(replacements).length===affected.length&&affected.every(k=>own(replacements,k)&&replacements[k]!==edit.id&&has(replacements[k])),'已绑定形象需要明确替代');
    next={...current,appearances:current.appearances.filter(a=>a.id!==edit.id),bindings:{...current.bindings,...replacements}};
  }else if(edit.kind==='humanEnabled'){
    check(typeof edit.value==='boolean','人类形象开关无效');next={...current,humanEnabled:edit.value};
  }else throw Error('未知形象编辑操作');
  return validateHousehold(catalog,{...next,revision:current.revision+1});
}
export function changeAppearance(catalog,old,patch){
  const defs=definitions(catalog);
  let next=patch.bodyId&&patch.bodyId!==old.bodyId?{...newAppearance(defs,patch.bodyId),id:old.id,name:old.name,assetVersion:old.assetVersion}:old;
  const colors=patch.palette&&patch.palette!==next.palette?{}:{...next.colors};
  return normalizeNamed(catalog,{...next,...patch,colors:{...colors,...(patch.colors||{})}});
}
