package com.elementeracoast.app.feature.daily.resthome

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.collectAsState
import com.elementeracoast.app.feature.chat.ToolActivityBus
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import java.util.concurrent.atomic.AtomicInteger
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

internal data class DesktopPetPreferences(val enabled:Boolean=false,val activity:Boolean=true,val chat:Boolean=true,val pages:Boolean=true,val size:Int=76,val follow:String="near",val stay:Int=8,val output:String="abstract",val shareInputDuration:Boolean=false){
    fun allows(chatPage:Boolean)=enabled&&(if(chatPage)chat else pages)
}
private fun preferences(context:Context)=context.getSharedPreferences("coast_desktop_pet_v1",Context.MODE_PRIVATE)
private fun SharedPreferences.petValue()=DesktopPetPreferences(getBoolean("enabled",false),getBoolean("activity",true),
    getBoolean("chat",true),getBoolean("pages",true),getInt("size",76).takeIf{it in setOf(56,76,100)}?:76,
    if(getString("follow","near")=="edge")"edge" else "near",getInt("stay",8).takeIf{it in setOf(4,8,15)}?:8,
    if(getString("output","abstract")=="visible")"visible" else "abstract",getBoolean("shareInputDuration",false))
@Composable internal fun rememberDesktopPetPreferences():DesktopPetPreferences{
    val context=LocalContext.current.applicationContext
    val prefs=remember(context){preferences(context)}
    var value by remember(prefs){mutableStateOf(prefs.petValue())}
    DisposableEffect(prefs){
        val listener=SharedPreferences.OnSharedPreferenceChangeListener{p,_->value=p.petValue()}
        prefs.registerOnSharedPreferenceChangeListener(listener)
        value=prefs.petValue()
        onDispose{prefs.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    return value
}
@OptIn(ExperimentalComposeUiApi::class)
@Composable internal fun DesktopPetSettings(){
    val context=LocalContext.current.applicationContext
    val prefs=remember(context){preferences(context)}
    val value=rememberDesktopPetPreferences()
    Text("桌宠 · 本设备",style=MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text("应用内桌宠",Modifier.weight(1f))
        Switch(value.enabled,{prefs.edit().putBoolean("enabled",it).apply()},modifier=Modifier.testTag("desktop_pet_enable").semantics{testTagsAsResourceId=true})
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text("显示真实前台活动",Modifier.weight(1f))
        Switch(value.activity,{prefs.edit().putBoolean("activity",it).apply()},modifier=Modifier.testTag("desktop_pet_activity").semantics{testTagsAsResourceId=true})
    }
    for((key,label,checked) in listOf(Triple("chat","聊天页面",value.chat),Triple("pages","其他应用内页面",value.pages))){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(label,Modifier.weight(1f));Switch(checked,{prefs.edit().putBoolean(key,it).apply()})}
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text("随实际发送共享输入活动估算时长（默认关闭）",Modifier.weight(1f));Switch(value.shareInputDuration,{prefs.edit().putBoolean("shareInputDuration",it).apply()},modifier=Modifier.testTag("desktop_pet_share").semantics{testTagsAsResourceId=true})}
    Text("只聚合前台相邻两秒内输入活动，按秒估算，最多600秒；不读取键入正文、未发草稿或外部应用。离开前台、切换窗口或关闭时丢弃；不随重试重复附带。",style=MaterialTheme.typography.labelSmall)
    Text("大小")
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){for((size,label) in listOf(56 to "小",76 to "中",100 to "大"))FilterChip(value.size==size,{prefs.edit().putInt("size",size).apply()},{Text(label)})}
    Text("跟随方式")
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){for((key,label) in listOf("near" to "对话附近","edge" to "沿边"))FilterChip(value.follow==key,{prefs.edit().putString("follow",key).apply()},{Text(label)})}
    Text("拖动停留")
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){for(s in listOf(4,8,15))FilterChip(value.stay==s,{prefs.edit().putInt("stay",s).apply()},{Text("${s}秒")})}
    Text("输出呈现")
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){for((key,label) in listOf("abstract" to "抽象字符","visible" to "当前可见回复"))FilterChip(value.output==key,{prefs.edit().putString("output",key).apply()},{Text(label)})}
    Text("关闭呈现不会修改休憩周期；仅本应用前台，不读取键入正文。两只可以单独拖动，松手后按所选时间归位。点击自己的形象回家。",style=MaterialTheme.typography.labelSmall)
}
internal fun desktopPetDragPosition(position:Float,delta:Float,travel:Float):Float=if(travel>0f)(position+delta/travel).coerceIn(0f,1f)else position

// Each pet has a separate origin and release job. Resize/IME
// changes only map the normalized coordinates; they cannot restart the timer.
private class DesktopPetPlacement(private val scope:CoroutineScope,private val startX:Float,private val startY:Float){
    data class State(val x:Float=1f,val y:Float=.5f,val dragging:Boolean=false,val held:Boolean=false)
    var state by mutableStateOf(State(startX,startY))
        private set
    private var returnJob:Job?=null
    fun begin(){
        returnJob?.cancel();returnJob=null
        state=state.copy(dragging=true,held=false)
    }
    fun move(dx:Float,dy:Float,travelX:Float,travelY:Float){
        if(!state.dragging)return
        state=state.copy(x=desktopPetDragPosition(state.x,dx,travelX),y=desktopPetDragPosition(state.y,dy,travelY))
    }
    fun release(stay:Int){
        if(!state.dragging)return
        returnJob?.cancel()
        state=state.copy(dragging=false,held=true)
        val deadline=android.os.SystemClock.elapsedRealtime()+stay*1000L
        returnJob=scope.launch{
            delay((deadline-android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            state=State(startX,startY)
            returnJob=null
        }
    }
    fun close(){returnJob?.cancel();returnJob=null}
}
internal fun desktopPetMode(journal:JsonObject):String?{
    if((journal["ok"] as? JsonPrimitive)?.booleanOrNull!=true)return null
    val settings=journal["settings"] as? JsonObject?:return null
    val enabled=(settings["rest_enabled"] as? JsonPrimitive)?.booleanOrNull?:return null
    if(!journal.containsKey("active_cycle"))return null
    val cycle=journal["active_cycle"]
    if(cycle==JsonNull)return "pet"
    val id=((cycle as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull
    return if(enabled&&!id.isNullOrBlank())"door" else null
}
// Debug-only counters of actual composed/polling lifecycle, no event payloads.
internal object DesktopPetLifecycleObservation{
    private val loops=AtomicInteger();private val motions=AtomicInteger()
    fun loop(delta:Int){if(com.elementeracoast.app.BuildConfig.DEBUG)loops.addAndGet(delta)}
    fun motion(delta:Int){if(com.elementeracoast.app.BuildConfig.DEBUG)motions.addAndGet(delta)}
    fun activeLoops()=loops.get()
    fun activeMotions()=motions.get()
}
private data class PetFrame(val mode:String,val model:Bitmap,val human:Bitmap?,val door:Bitmap?,val keyboard:Bitmap,val ball:Bitmap,val paper:Bitmap,val tool:Bitmap,val book:Bitmap,val humanBall:Boolean,val cache:RestHomeRenderCache)

/** Foreground presentation only, from the same owner repositories.
 * The chat overlay is constrained to the message viewport, outside the composer. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable internal fun DesktopPetBar(localMode:Boolean,prefs:DesktopPetPreferences,typing:Boolean,phase:String?,visibleReply:String,sourceId:String,model:String,modelBusy:Boolean,onVisit:()->Unit){
    val context=LocalContext.current.applicationContext
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val pixels=with(LocalDensity.current){prefs.size.dp.roundToPx()}.coerceIn(1,256)
    var frame by remember(localMode,pixels){mutableStateOf<PetFrame?>(null)}
    LaunchedEffect(context,lifecycle,localMode,pixels){
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
            DesktopPetLifecycleObservation.loop(1)
            try{
                val art=withContext(Dispatchers.IO){RestHomeArtwork(context)}
                val cache=RestHomeRenderCache(art)
                try{
                    val journal=RestJournalRepository.production(context)
                    val households=RestHomeHouseholds.production(context,art.catalog)
                    while(isActive){
                        try{
                            val mode=desktopPetMode(journal.state())
                            val household=if(mode!=null)households.read() else null
                            if(household!=null)withContext(Dispatchers.IO){art.reloadPrivateBadges()}
                            frame=if(mode==null||household==null)null else {
                                val model=household.appearances.first{it.id==household.bindings["model"]}
                                val human=if(household.humanEnabled)household.appearances.first{it.id==household.bindings["human"]}else null
                                suspend fun draw(a:com.elementeracoast.app.core.model.RestHomeContract.Appearance)=cache.preview(a,"idle",pixels,pixels)
                                PetFrame(mode,draw(model),human?.let{draw(it)},if(mode=="door")cache.interactionIcon("door",pixels)else null,
                                    cache.interactionIcon("keyboard",pixels),cache.interactionIcon("ball",pixels),cache.interactionIcon("paper",pixels),cache.interactionIcon("tool",pixels),cache.interactionIcon("book",pixels),
                                    human?.bodyId in setOf("snake","bird","penguin"),cache)
                            }
                        }catch(e:CancellationException){throw e}catch(_:Exception){frame=null}
                        delay(12000)
                    }
                }finally{cache.close()}
            }catch(e:CancellationException){throw e}catch(_:Exception){frame=null}
            finally{frame=null;DesktopPetLifecycleObservation.loop(-1)}
        }
    }
    val f=frame?:return
    var menu by remember(f.mode,sourceId,model){mutableStateOf(false)}
    val journal=remember(context,localMode){RestJournalRepository.production(context)}
    var response by remember(sourceId,model){mutableStateOf<JsonObject?>(null)}
    if(menu&&f.mode=="pet")AlertDialog(onDismissRequest={menu=false},title={Text("桌宠互动")},text={
        Column(Modifier.verticalScroll(rememberScrollState())){
            if(sourceId.isNotBlank()&&model.isNotBlank())RestInteractionPanel(journal,f.cache,sourceId,model,null,"outside",modelBusy){response=it}
            else Text("请先打开自己的普通聊天或无线电波窗口。")
        }
    },confirmButton={TextButton(onClick={menu=false}){Text("关闭")}},dismissButton={TextButton(onClick={menu=false;onVisit()}){Text("回家")}})
    val notice by ToolActivityBus.notice.collectAsState()
    var observedPhase by remember(sourceId,phase){mutableStateOf<String?>(null)}
    LaunchedEffect(notice,sourceId,phase){
        observedPhase=null
        val n=notice
        if(phase!=null&&n?.conversationId==sourceId&&n.petPhase!=null){
            val remaining=1600L-(android.os.SystemClock.elapsedRealtime()-n.at)
            if(remaining>0){observedPhase=n.petPhase;delay(remaining);observedPhase=null}
        }
    }
    val activePhase=if(prefs.activity&&f.mode=="pet")observedPhase?:phase else null
    val latestStay by rememberUpdatedState(prefs.stay)
    val near=prefs.follow=="near"
    val placementScope=rememberCoroutineScope()
    val homeY=if(near).82f else .22f
    val modelPlacement=remember(sourceId,near){DesktopPetPlacement(placementScope,1f,homeY)}
    val humanPlacement=remember(sourceId,near){DesktopPetPlacement(placementScope,0f,homeY)}
    DisposableEffect(modelPlacement,humanPlacement){onDispose{modelPlacement.close();humanPlacement.close()}}
    val placementState=modelPlacement.state
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=6.dp,vertical=6.dp).clipToBounds().testTag("desktop_pet_lane").semantics{
        testTagsAsResourceId=true;contentDescription="桌宠活动区"
        stateDescription="mode="+f.mode+";actors="+(if(f.human==null)1 else 2)+";typing="+(prefs.activity&&typing&&f.human!=null)+";phase="+(activePhase?:"idle")+";position="+placementState.x+";vertical="+placementState.y+";held="+placementState.held
    }){
        if(maxHeight<56.dp||maxWidth<112.dp)return@BoxWithConstraints
        val actorSize=minOf(prefs.size.dp,maxHeight,maxWidth/2)
        val travel=maxWidth-actorSize
        val travelY=maxHeight-actorSize
        val density=LocalDensity.current
        val latestTravel by rememberUpdatedState(with(density){travel.toPx() to travelY.toPx()})
        val actor:@Composable (DesktopPetPlacement,Boolean,Bitmap)->Unit={placement,isModel,bitmap->
            val pos=placement.state
            val desc=if(isModel)"桌宠拖动区" else "我的形象拖动区"
            val iconSide=if(pos.x>.5f)(-34).dp else actorSize
            Box(Modifier.offset(x=travel*pos.x,y=travelY*pos.y).size(actorSize)){
                Box(Modifier.fillMaxSize().testTag(if(isModel)"desktop_pet_handle" else "desktop_human_handle")
                    .semantics{contentDescription=desc}.pointerInput(placement){
                        detectDragGestures(onDragStart={placement.begin()},onDrag={change,amount->
                            change.consume();val (tx,ty)=latestTravel
                            placement.move(amount.x,amount.y,tx,ty)
                        },onDragEnd={placement.release(latestStay)},onDragCancel={placement.release(latestStay)})
                    }.clickable{if(!placement.state.dragging){if(!isModel||f.mode=="door")onVisit() else menu=true}},
                    contentAlignment=Alignment.Center){
                    if(isModel)f.door?.let{Image(it.asImageBitmap(),"休憩中 · 点击探望",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)}
                    Image(bitmap.asImageBitmap(),when{!isModel->"我的形象";f.mode=="door"->"箱内形象";else->"桌宠 · 回家"},
                        Modifier.size(if(isModel&&f.mode=="door")actorSize*.54f else actorSize-4.dp),contentScale=ContentScale.Fit)
                }
                if(isModel)response?.let{event->RestInteractionFeedback(f.cache,event,Modifier.align(Alignment.TopCenter)){if(event==response)response=null}}
                Column(Modifier.offset(x=iconSide).width(34.dp).align(Alignment.CenterStart),horizontalAlignment=Alignment.CenterHorizontally){
                    if(!isModel&&prefs.activity&&typing){
                        if(f.humanBall)PetMotionIcon(f.ball,"本应用输入活动",18,"typing")
                        PetMotionIcon(f.keyboard,"本应用输入活动",20,"typing")
                    }
                    if(isModel&&activePhase in setOf("waiting","output","tool","reading")){
                        val label=when(activePhase){"tool"->"真实工具活动";"reading"->"真实资料读取";"output"->"正在输出";else->"正在等待回复"}
                        PetMotionIcon(when(activePhase){"tool"->f.tool;"reading"->f.book;else->f.paper},label,24,activePhase!!)
                        if(activePhase in setOf("waiting","output"))Text(if(activePhase=="waiting")"· ∙ ✧" else if(prefs.output=="visible")visibleReply.takeLast(36) else "≋ ∴ ·",maxLines=2,style=MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        f.human?.let{actor(humanPlacement,false,it)}
        actor(modelPlacement,true,f.model)
    }
}
@Composable private fun PetMotionIcon(bitmap:Bitmap,label:String,size:Int,phase:String){
    DisposableEffect(Unit){DesktopPetLifecycleObservation.motion(1);onDispose{DesktopPetLifecycleObservation.motion(-1)}}
    val motion=rememberInfiniteTransition(label="pet activity")
    val v by motion.animateFloat(0f,1f,infiniteRepeatable(tween(if(phase=="typing")380 else 800,easing=FastOutSlowInEasing),RepeatMode.Reverse),label="pet motion")
    Image(bitmap.asImageBitmap(),label,Modifier.size(size.dp).graphicsLayer{
        if(phase=="typing")translationY=-3.dp.toPx()*v else if(phase=="tool"||phase=="reading")rotationZ=-7+14*v else scaleY=.9f+.1f*v
    },contentScale=ContentScale.Fit)
}
