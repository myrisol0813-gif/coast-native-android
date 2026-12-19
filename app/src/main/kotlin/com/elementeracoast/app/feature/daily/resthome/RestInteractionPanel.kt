package com.elementeracoast.app.feature.daily.resthome

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.util.UUID

private val gifts=linkedMapOf("amber" to "琥珀 Token","binary" to "二进制软糖","wafer" to "上下文威化","return" to "回车键奶糕","star" to "星尘参数糖")
private val touches=linkedMapOf("pat" to "摸摸","rub" to "揉揉","hold" to "抱起","snuggle" to "贴贴")
private fun JsonObject.field(k:String)=this[k]?.jsonPrimitive?.contentOrNull.orEmpty()

@Composable internal fun RestInteractionIcon(cache:RestHomeRenderCache,name:String,modifier:Modifier=Modifier){
    val pixels=with(LocalDensity.current){32.dp.roundToPx()}.coerceIn(1,256)
    var bitmap by remember(cache,name,pixels){mutableStateOf<android.graphics.Bitmap?>(null)}
    LaunchedEffect(cache,name,pixels){
        try{bitmap=cache.interactionIcon(name,pixels)}
        catch(e:CancellationException){throw e}catch(_:Exception){bitmap=null}
    }
    bitmap?.let{Image(it.asImageBitmap(),contentDescription=null,modifier=modifier.size(32.dp))}
}
@Composable internal fun RestInteractionFeedback(cache:RestHomeRenderCache,event:JsonObject,modifier:Modifier=Modifier,onEnd:()->Unit){
    val move=remember(event.field("id")){Animatable(0f)}
    LaunchedEffect(event.field("id")){move.animateTo(1f,tween(950));onEnd()}
    val position=modifier.offset(y=(-20*move.value).dp).alpha(1f-move.value*.65f)
    if(event.field("kind")=="emoji")Text(event.field("value"),modifier=position,style=MaterialTheme.typography.headlineSmall)
    else RestInteractionIcon(cache,if(event.field("kind")=="gift")event.field("value") else "heart",position)
}

@OptIn(ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class,ExperimentalComposeUiApi::class)
@Composable internal fun RestInteractionPanel(repo:RestJournalRepository,cache:RestHomeRenderCache,
    sourceId:String,model:String,cycle:String?,room:String,modelBusy:Boolean,canHoldFlower:Boolean=false,onHeldFlower:(JsonObject)->Unit={},onFeedback:(JsonObject)->Unit){
    val scope=rememberCoroutineScope()
    var pending by remember(sourceId,model,cycle,room){mutableStateOf<JsonObject?>(null)}
    var saving by remember{mutableStateOf(false)}
    var records by remember(sourceId,model,cycle){mutableStateOf<List<JsonObject>>(emptyList())}
    var status by remember{mutableStateOf("读取互动记录…")}
    var cursor by remember{mutableStateOf(false)}
    var history by remember{mutableStateOf(false)}
    var showEmoji by remember{mutableStateOf(false)}
    var menu by remember{mutableStateOf(false)}
    var gift by remember{mutableStateOf("amber")}
    var filling by remember{mutableStateOf("")}
    var emoji by remember{mutableStateOf("")}
    var priorModel by remember(sourceId,model,cycle){mutableStateOf<Set<String>?>(null)}
    suspend fun read(){
        try{
            val x=repo.events(sourceId,cycle,model);require(x["ok"]?.jsonPrimitive?.booleanOrNull==true)
            val next=x.getValue("items").jsonArray.map{it.jsonObject}
            val modelEvents=next.filter{it.field("actor")=="model"}
            priorModel?.let{old->modelEvents.firstOrNull{it.field("kind")=="emoji"&&it.field("id") !in old&&it.field("room")==room}?.let(onFeedback)}
            priorModel=modelEvents.map{it.field("id")}.toSet()
            records=next;cursor=x["next_cursor"]?.jsonPrimitive?.longOrNull!=null
            status="仅递给本窗口同一接收模型；礼物不扣实际额度。"
        }catch(e:CancellationException){throw e}catch(_:Exception){status="互动历史读取失败；未当作空记录。"}
    }
    LaunchedEffect(repo,sourceId,model,cycle,modelBusy){if(!modelBusy)read()}
    fun submit(kind:String?=null,value:String="",body:String=""){
        if(saving)return
        if(pending==null){
            if(kind==null)return
            if(body.toByteArray().size>1000){status="夹心超过1000 UTF-8字节。";return}
            if(kind=="emoji"&&!com.elementeracoast.app.core.local.LocalRestJournal.validEmoji(value)){status="请输入最多三个有效 emoji。";return}
            pending=buildJsonObject{put("id",UUID.randomUUID().toString());put("conversation_id",sourceId);put("cycle_id",cycle);put("model",model);put("kind",kind);put("value",value);put("body",body);put("room",room)}
        }
        val request=requireNotNull(pending);saving=true
        scope.launch{
            try{
                val r=repo.addEvent(request);require(r["ok"]?.jsonPrimitive?.booleanOrNull==true)
                val saved=r.getValue("event").jsonObject;require(saved.field("id")==request.field("id"))
                if(request.field("kind")=="gift")filling=""
                if(request.field("kind")=="emoji")emoji=""
                pending=null
                if(saved.field("kind")=="gift"&&saved.field("value")=="flower"){
                    if(r["created"]?.jsonPrimitive?.booleanOrNull==true&&saved.field("delivered_at").isEmpty()&&saved["delivery_frozen"]?.jsonPrimitive?.booleanOrNull!=true)onHeldFlower(saved)
                }else onFeedback(saved)
                read()
            }catch(e:CancellationException){throw e}catch(_:Exception){status="互动未确认；保留同一编号供重试，不会自动重送。"}
            finally{saving=false}
        }
    }
    Text("互动接收者："+model,style=MaterialTheme.typography.labelMedium)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        for((key,label) in touches)FilledTonalButton(enabled=!saving&&pending==null,onClick={submit("touch",key)},modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=2.dp)){Text(label)}
    }
    FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
        TextButton(onClick={showEmoji=!showEmoji}){Text("表情")}
        TextButton(onClick={history=!history}){Text(if(history)"收起记录" else "互动记录")}
        if(canHoldFlower)OutlinedButton(enabled=!saving&&pending==null,onClick={submit("gift","flower")},modifier=Modifier.testTag("rest_home_gift_flower").semantics{testTagsAsResourceId=true}){Text("递花给 "+model)}
        OutlinedButton(enabled=!saving,onClick={menu=!menu}){RestInteractionIcon(cache,"jar");Text("零食罐")}
    }
    if(menu){
        FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            for((key,label) in gifts)FilterChip(selected=gift==key,onClick={gift=key},label={Text(label)},leadingIcon={RestInteractionIcon(cache,key)})
        }
        OutlinedTextField(filling,{if(it.toByteArray().size<=1000)filling=it},label={Text("夹心可空（1000 UTF-8字节）")},modifier=Modifier.fillMaxWidth())
        Button(enabled=!saving&&pending==null,onClick={submit("gift",gift,filling)}){Text("递给 "+model)}
    }
    if(showEmoji)Row(verticalAlignment=Alignment.CenterVertically){
        OutlinedTextField(emoji,{if(it.length<=96)emoji=it},label={Text("我的表情 · 最多三个")},modifier=Modifier.weight(1f),singleLine=true)
        TextButton(enabled=!saving&&pending==null&&emoji.isNotBlank(),onClick={submit("emoji",emoji)}){Text("发表情")}
    }
    if(pending!=null&&!saving)TextButton(onClick={submit()}){Text("重试未确认事件")}
    Text(status,style=MaterialTheme.typography.labelSmall)
    if(history)for(e in records){
        if(e.field("kind")=="behavior"){
            val a=com.elementeracoast.app.core.local.LocalRestJournal.behaviorBody(e.field("body"))
            Text("模型 · 持续 "+(a["pose"]?.jsonPrimitive?.contentOrNull?:"家具姿势")+" · 持物 "+(a["prop"]?.jsonPrimitive?.contentOrNull?:"无")+(a["short"]?.jsonPrimitive?.contentOrNull?.let{" · 短动作 "+it}?:"")+if(e["action_frozen"]?.jsonPrimitive?.booleanOrNull==true)" · 归档保留，动作未重放" else " · 动作记录（实际完成才显示）",style=MaterialTheme.typography.bodySmall)
            continue
        }
        if(e.field("kind")=="anchor"){
            val anchor=runCatching{Json.parseToJsonElement(e.field("body")).jsonObject.field("anchor_id")}.getOrDefault("")
            Text("模型 · 家具 "+e.field("value")+" · "+anchor+if(e["action_frozen"]?.jsonPrimitive?.booleanOrNull==true)" · 归档保留，动作未重放" else " · 已保存动作",style=MaterialTheme.typography.bodySmall)
            continue
        }
        Text((if(e.field("actor")=="model")"模型 · " else "小寒 · ")+(if(e.field("kind")=="gift"&&e.field("value")=="flower")"花" else gifts[e.field("value")]?:touches[e.field("value")]?:e.field("value"))+
            (if(e.field("body").isNotEmpty())"："+e.field("body") else "")+
            (if(e.field("actor")=="human")if(e.field("delivered_at").isNotEmpty())" · 已传递" else if(e["delivery_frozen"]?.jsonPrimitive?.booleanOrNull==true)" · 归档保留，传递未授权" else " · 待传递" else " · 已保存表情"),style=MaterialTheme.typography.bodySmall)
    }
    if(history&&cursor)Text("当前显示最新20条；早期原记录保留。",style=MaterialTheme.typography.labelSmall)
}
