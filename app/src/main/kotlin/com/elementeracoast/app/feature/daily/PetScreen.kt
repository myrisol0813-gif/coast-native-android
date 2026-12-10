package com.elementeracoast.app.feature.daily

import android.os.SystemClock
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.flow.first
import kotlin.math.ceil
import kotlin.math.floor
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import com.elementeracoast.app.core.local.NativeWorkspace
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.elementeracoast.app.core.model.RestFurniture
import com.elementeracoast.app.core.model.RestHomeContract
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import com.elementeracoast.app.core.model.RestHomeEditor
import com.elementeracoast.app.feature.daily.resthome.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState

private data class HomeSession(val art:RestHomeArtwork,val cache:RestHomeRenderCache,val catalogMs:Long)
private data class WardrobeSession(val art:RestHomeArtwork,val store:RestHomeHouseholds,val editor:RestHomeEditor)
private data class HomeFrame(val frame:RestHomeRenderCache.Frame,val household:RestHomeContract.Household?,val modelPresent:Boolean,val modelAnchor:Pair<String,String>?,val humanAnchor:Pair<String,String>?,val furnitureRevision:Int?,val pixelWidth:Int)

private val roomDefaults=RestFurniture.rooms.associateWith(RestFurniture::defaultName)
private enum class RoomSceneSize(val key:String,val label:String,val fraction:Float){
    SMALL("small","小",.42f),DEFAULT("default","默认",2f/3f),LARGE("large","大",.85f);
    fun step(delta:Int)=entries[(ordinal+delta).coerceIn(0,entries.lastIndex)]
    companion object{fun read(raw:String?)=entries.firstOrNull{it.key==raw}?:DEFAULT}
}
private fun roomViewPreferences(context:android.content.Context)=context.getSharedPreferences(
    if(NativeWorkspace.isLocal)"coast_rest_home_view_local_v1" else "coast_rest_home_view_online_v1",android.content.Context.MODE_PRIVATE)

private fun LayoutCoordinates.unclippedRootRect():Rect{
    val origin=localToRoot(Offset.Zero)
    return Rect(origin.x,origin.y,origin.x+size.width,origin.y+size.height)
}

@OptIn(ExperimentalLayoutApi::class,ExperimentalComposeUiApi::class)

@Composable
internal fun PetScreen(onOpenSource:(com.elementeracoast.app.core.model.ChatSearchHit)->Unit={},sourceId:String="",sourceTitle:String="",onSend:(String,String,String,String,(String)->Unit)->Unit={_,_,_,_,_->},busy:Boolean=false,selectedModel:String="",onFurnitureOpen:(String,String?)->Unit={_,_->},initialRoom:String="living",onRoomChanged:(String)->Unit={}) {
    val context=LocalContext.current.applicationContext
    val pageId=remember{RestHomeObservation.page()}
    DisposableEffect(pageId){
        RestHomeObservation.record(pageId,"none","PAGE_ENTER")
        onDispose{RestHomeObservation.record(pageId,"none","PAGE_LEAVE")}
    }
    val owner=LocalLifecycleOwner.current
    var foreground by remember(owner){mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))}
    DisposableEffect(owner){
        val observer=LifecycleEventObserver{_,_->foreground=owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)}
        owner.lifecycle.addObserver(observer)
        onDispose{owner.lifecycle.removeObserver(observer)}
    }
    var room by remember{mutableStateOf(initialRoom)}
    // Device presentation only; authoritative layout IDs and archives stay intact.
    val viewPrefs=remember(context){roomViewPreferences(context)}
    var sceneSize by remember(viewPrefs){mutableStateOf(RoomSceneSize.read(viewPrefs.getString("scene_size",null)))}
    var roomNames by remember{mutableStateOf(roomDefaults)}
    var namingRoom by remember{mutableStateOf<String?>(null)}
    var namingBase by remember{mutableStateOf<RestFurnitureRepository.Receipt?>(null)}
    var nameSaving by remember{mutableStateOf(false)}
    var nameDraft by remember{mutableStateOf("")}
    var viewIssue by remember{mutableStateOf<String?>(null)}
    var wardrobe by remember{mutableStateOf<WardrobeSession?>(null)}
    var journal by remember{mutableStateOf(false)}
    val journalRepo=remember(context){RestJournalRepository.production(context)}
    var furnitureEditing by remember{mutableStateOf(false)}
    var furniture by remember(room){mutableStateOf<RestFurnitureRepository.Receipt?>(null)}
    var furnitureFailed by remember(room){mutableStateOf(false)}
    var association by remember(room){mutableStateOf<RestHomeContract.Instance?>(null)}
    var associationError by remember(room){mutableStateOf<String?>(null)}
    val side=remember(context){SideRoomsRepository.production(context)}
    val scope=rememberCoroutineScope()
    val editing=wardrobe!=null||journal||furnitureEditing
    var journalState by remember(sourceId,selectedModel,room){mutableStateOf<JsonObject?>(null)}
    var journalFailed by remember{mutableStateOf(false)}
    var journalRetry by remember{mutableIntStateOf(0)}
    var text by remember{mutableStateOf("")}
    var recall by remember{mutableStateOf(false)}
    var feedback by remember(room,foreground,editing){mutableStateOf<JsonObject?>(null)}
    var currentLogs by remember{mutableStateOf<List<JsonObject>>(emptyList())}
    var lastCycleId by remember{mutableStateOf<String?>(null)}
    var logFailed by remember{mutableStateOf(false)}
    var submitted by remember(sourceId,selectedModel,room,foreground,editing){mutableStateOf<Pair<String,Set<String>>?>(null)}
    var freshBehaviorTurn by remember(sourceId,selectedModel,room,foreground,editing){mutableStateOf<String?>(null)}
    var consumedBehaviorId by remember(sourceId,selectedModel,room,foreground,editing){mutableStateOf<String?>(null)}
    var reload by remember{mutableIntStateOf(0)}
    var retryHousehold by remember{mutableIntStateOf(0)}
    var session by remember{mutableStateOf<HomeSession?>(null)}
    var artError by remember{mutableStateOf<String?>(null)}
    var renderError by remember{mutableStateOf<String?>(null)}
    var renderCategory by remember{mutableStateOf<String?>(null)}
    var householdRead by remember{mutableStateOf<RestHomeReadState>(RestHomeReadState.Loading)}
    var householdMs by remember{mutableLongStateOf(0L)}
    var frame by remember{mutableStateOf<HomeFrame?>(null)}
    var width by remember{mutableIntStateOf(0)}
    var canvasHeight by remember{mutableIntStateOf(0)}
    var headerHeight by remember{mutableIntStateOf(0)}
    val paint=remember{android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)}
    // Cancel reads on leaving/background and discard the whole page-owned cache.
    LaunchedEffect(reload,foreground){
        if(!foreground){
            // Cancel the keyed rendering effects and release all page-owned
            // raster references/cache when the Activity is no longer visible.
            session?.cache?.close();session=null;frame=null
            RestHomeObservation.record(pageId,"none","BACKGROUND");return@LaunchedEffect
        }
        artError=null;renderError=null;renderCategory=null
        householdRead=RestHomeReadState.Loading;householdMs=0
        RestHomeObservation.record(pageId,"none","CATALOG_START")
        session?.cache?.close();session=null;frame=null
        val start=SystemClock.elapsedRealtime()
        val art=try{
            withContext(Dispatchers.IO){RestHomeArtwork(context)}
        }catch(e:CancellationException){RestHomeObservation.record(pageId,"none","LOAD_CANCELLED");throw e}
        catch(e:Exception){
            artError=RestHomeObservation.category(e)
            RestHomeObservation.record(pageId,"none","LOAD_ERROR","phase=catalog category="+artError)
            return@LaunchedEffect
        }
        val catalogMs=SystemClock.elapsedRealtime()-start
        RestHomeObservation.record(pageId,"none","CATALOG_DONE","elapsedMs="+catalogMs)
        // The verified APK masters are drawable even while the remote document
        // is pending or unavailable. No local/remote data is copied or created.
        session=HomeSession(art,RestHomeRenderCache(art),catalogMs)
    }
    val active=session
    DisposableEffect(active){onDispose{active?.cache?.close()}}
    LaunchedEffect(active,retryHousehold,foreground,editing){
        if(active==null||!foreground||editing)return@LaunchedEffect
        householdRead=RestHomeReadState.Loading
        val readStart=SystemClock.elapsedRealtime()
        householdRead=RestHomeReadState.load{RestHomeHouseholds.production(context,active.art.catalog).read()}
        householdMs=SystemClock.elapsedRealtime()-readStart
        val failure=householdRead as? RestHomeReadState.Unavailable
        if(failure!=null)RestHomeObservation.record(pageId,"none","LOAD_ERROR","phase=household category="+failure.reason.name)
        else RestHomeObservation.record(pageId,"none","HOUSEHOLD_DONE","elapsedMs="+householdMs)
    }
    LaunchedEffect(foreground,reload,editing,busy,journalRetry,sourceId,selectedModel,room){
        if(!foreground||editing||busy)return@LaunchedEffect
        // A failed online read must never leave the previous cycle actionable.
        // Clearing this page snapshot does not change the authoritative journal.
        RestHomeObservation.record(pageId,room,"JOURNAL_REFRESH_BEGIN")
        journalState=null;journalFailed=false
        try{val x=journalRepo.state(sourceId,selectedModel,room);require(x["ok"]?.jsonPrimitive?.booleanOrNull==true);journalState=x;RestHomeObservation.record(pageId,room,"JOURNAL_REFRESH_READY")}
        catch(e:CancellationException){throw e}catch(e:Exception){journalState=null;currentLogs=emptyList();journalFailed=true}
    }
    val cycle=journalState?.get("active_cycle") as? JsonObject
    val enabled=(journalState?.get("settings") as? JsonObject)?.get("rest_enabled")?.jsonPrimitive?.booleanOrNull==true
    val selectedAnchor=if(enabled)journalState?.get("model_anchor") as? JsonObject else null
    val selectedRoom=selectedAnchor?.get("room")?.jsonPrimitive?.contentOrNull
    val modelPresent=!journalFailed&&cycle!=null&&(selectedRoom==null||selectedRoom==room)
    val cycleId=cycle?.get("id")?.jsonPrimitive?.contentOrNull
    LaunchedEffect(cycleId,foreground,busy,journalState,editing){
        if(!foreground||busy||editing||journalState==null||journalFailed)return@LaunchedEffect
        val target=cycleId?:lastCycleId?:return@LaunchedEffect
        if(cycleId!=null)lastCycleId=cycleId
        logFailed=false
        try{val response=journalRepo.notes("all","",null,5,target);currentLogs=(response["cycle_logs"] as? JsonArray)?.map{it.jsonObject}.orEmpty()
            submitted?.let{(sent,old)->
                val matches=currentLogs.filter{row->row["conversation_id"]?.jsonPrimitive?.contentOrNull==sourceId&&row["turn_id"]?.jsonPrimitive?.contentOrNull !in old&&(row["messages"] as? JsonArray)?.any{m->m.jsonObject["role"]?.jsonPrimitive?.content=="user"&&m.jsonObject["content"]?.jsonPrimitive?.content==sent.trim()}==true}
                if(matches.size==1){val row=matches.single();if(text==sent)text="";submitted=null}
            }
        }
        catch(e:CancellationException){throw e}catch(e:Exception){currentLogs=emptyList();logFailed=true}
    }
    LaunchedEffect(active,room,foreground,editing,reload){
        if(active==null||!foreground||editing)return@LaunchedEffect
        furniture=null;furnitureFailed=false
        val repository=RestFurnitureRepository.production(context,active.art.catalog)
        try{
            val current=repository.read(room);furniture=current
            roomNames=roomNames+(room to RestFurniture.displayName(room,current.layout))
        }catch(e:CancellationException){throw e}catch(e:Exception){furnitureFailed=true}
        for(id in RestFurniture.rooms.filter{it!=room}){
            try{val other=repository.read(id);roomNames=roomNames+(id to RestFurniture.displayName(id,other.layout))}
            catch(e:CancellationException){throw e}catch(_:Exception){roomNames=roomNames+(id to RestFurniture.defaultName(id))}
        }
    }
    val visibleHousehold=householdRead.documentOrNull
    var humanAnchor by remember(room,foreground,editing,furniture?.revision,visibleHousehold?.revision){mutableStateOf<Pair<String,String>?>(null)}
    val modelAnchor=selectedAnchor?.takeIf{v->selectedRoom==room&&furniture!=null&&v["revision"]?.jsonPrimitive?.intOrNull==furniture?.revision}?.let{v->
        val instance=v["instanceId"]?.jsonPrimitive?.contentOrNull
        val anchor=v["anchorId"]?.jsonPrimitive?.contentOrNull
        val instances=furniture?.layout?.instances?:active?.art?.defaultInstances(room).orEmpty()
        if(instance!=null&&anchor!=null&&instances.any{it.id==instance&&it.visible&&active?.art?.catalog?.furniture?.get(it.assetId)?.anchors?.any{a->a.id==anchor}==true})instance to anchor else null
    }
    LaunchedEffect(modelAnchor){if(modelAnchor!=null&&humanAnchor==modelAnchor)humanAnchor=null}
    LaunchedEffect(active,visibleHousehold,room,width,foreground,editing,modelPresent,furniture,humanAnchor,modelAnchor){
        frame=null
        if(active==null||width<=0||!foreground||editing)return@LaunchedEffect
        renderError=null;renderCategory=null
        val requestRoom=room;val requestWidth=width
        if(RestHomeObservation.enabled)RestHomeObservation.record(pageId,requestRoom,"RENDER_START","width="+requestWidth+";modelPresent="+modelPresent+";journalConfirmed="+(journalState!=null))
        try{
            val rendered=active.cache.render(requestRoom,visibleHousehold,requestWidth,modelPresent=modelPresent,layout=furniture?.layout?.instances,humanAnchor=humanAnchor,modelAnchor=modelAnchor){stage,index->
                if(RestHomeObservation.enabled)RestHomeObservation.record(pageId,requestRoom,stage,"index="+index)
            }
            frame=HomeFrame(rendered,visibleHousehold,modelPresent,modelAnchor,humanAnchor,furniture?.revision,requestWidth)
            if(RestHomeObservation.enabled)RestHomeObservation.record(pageId,requestRoom,"FRAME_READY","catalogMs="+active.catalogMs+";householdMs="+householdMs+";hits="+rendered.hits+";misses="+rendered.misses+";"+rendered.metrics())
        }catch(e:CancellationException){RestHomeObservation.record(pageId,requestRoom,"RENDER_CANCELLED");throw e}
        catch(e:Exception){renderCategory=RestHomeObservation.category(e)
            RestHomeObservation.record(pageId,requestRoom,"RENDER_ERROR","category="+renderCategory)
            renderError=if(e is RestHomeBadgeUnavailable)
            "当前版本尚未包含未核准的徽章素材；原形象没有被修改。"
        else "原画暂时无法绘制；没有省略图层或替换形象。"}
        catch(e:LinkageError){renderCategory=RestHomeObservation.category(e);RestHomeObservation.record(pageId,requestRoom,"RENDER_ERROR","category="+renderCategory);renderError="原生绘制库不可用；未使用降质替代。"}
    }
    if(furnitureEditing&&active!=null&&furniture!=null){RestFurnitureEditor(active.art,active.cache,RestFurnitureRepository.production(context,active.art.catalog),room,requireNotNull(furniture)){furnitureEditing=false};return}
    if(journal){RestJournalScreen(journalRepo,{journal=false},onOpenSource);return}
    wardrobe?.let{draft->
        RestHomeWardrobe(draft.art,draft.editor,draft.store,foreground,
            onSaved={saved,message,badgeChanged->householdRead=RestHomeReadState.Ready(saved);wardrobe=null;if(badgeChanged){viewIssue=message;reload++}},
            onCancel={wardrobe=null})
        return
    }
    val rooms=roomDefaults.keys.map{it to roomNames.getValue(it)}
    namingRoom?.let{id->
        AlertDialog(onDismissRequest={if(!nameSaving)namingRoom=null},title={Text("房间名称")},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("名称与本房间布置一起保存，房间 ID 不变。",style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(nameDraft,{if(it.length<=40)nameDraft=it},enabled=!nameSaving,singleLine=true,label={Text("房间名称（最多40字符）")},
                    modifier=Modifier.fillMaxWidth().testTag("rest_home_room_name").semantics{testTagsAsResourceId=true})
                TextButton(enabled=!nameSaving,onClick={nameDraft=roomDefaults.getValue(id)}){Text("恢复默认名称")}
                viewIssue?.let{Text(it,style=MaterialTheme.typography.labelSmall)}
            }},
            confirmButton={TextButton(enabled=!nameSaving&&nameDraft.isNotBlank()&&active!=null&&namingBase!=null&&id==room,onClick={
                val session=requireNotNull(active);val receipt=requireNotNull(namingBase)
                val name=nameDraft
                nameSaving=true
                scope.launch{
                    try{
                        val normalized=RestFurniture.normalizeName(id,name)
                        val base=receipt.layout?:RestFurniture.Layout(id,1,session.art.loaded.layouts.getValue(id))
                        if(normalized!=base.name){
                            val saved=RestFurnitureRepository.production(context,session.art.catalog).save(receipt.revision,base.copy(name=normalized))
                            furniture=RestFurnitureRepository.Receipt(saved.revision,saved)
                            roomNames=roomNames+(id to RestFurniture.displayName(id,saved))
                        }
                        namingRoom=null;viewIssue=null
                    }catch(e:CancellationException){throw e}catch(e:Exception){viewIssue=e.message?:"房间名称保存未确认；保留草稿。"}
                    finally{nameSaving=false}
                }
            }){Text("保存名称")}},dismissButton={TextButton(enabled=!nameSaving,onClick={namingRoom=null}){Text("取消")}})
    }
    val current=frame?.takeIf{it.pixelWidth==width&&it.frame.plan.room==room&&it.household==visibleHousehold&&it.modelPresent==modelPresent&&it.modelAnchor==modelAnchor&&it.humanAnchor==humanAnchor&&it.furnitureRevision==furniture?.revision}?.frame
    val roomScroll=rememberScrollState()
    val humanLayer=current?.layers?.singleOrNull{it.plan.actor?.role=="human"}
    val humanActor=humanLayer?.plan?.actor
    val canHoldFlower=enabled&&cycleId!=null&&humanActor!=null&&humanActor.pose!="sleep"&&
        active?.art?.propCatalog?.get("mounts")?.jsonObject?.get(humanActor.appearance.bodyId) is JsonObject
    // A fresh committed human gift can temporarily replace only the giver's
    // existing actor bitmap. Never restore this presentation from the ledger.
    var flowerReceipt by remember(current,sourceId,selectedModel,cycleId,foreground,editing,enabled){mutableStateOf<JsonObject?>(null)}
    var heldFlower by remember(current,sourceId,selectedModel,cycleId,foreground,editing,enabled){mutableStateOf<android.graphics.Bitmap?>(null)}
    var flowerIssue by remember(current,sourceId,selectedModel,cycleId,foreground,editing,enabled){mutableStateOf<String?>(null)}
    LaunchedEffect(flowerReceipt,current,active,canHoldFlower,foreground){
        val event=flowerReceipt?:return@LaunchedEffect
        if(!canHoldFlower||!foreground||active==null||humanLayer==null||humanActor==null)return@LaunchedEffect
        if(event["conversation_id"]?.jsonPrimitive?.contentOrNull!=sourceId||event["model"]?.jsonPrimitive?.contentOrNull!=selectedModel||event["cycle_id"]?.jsonPrimitive?.contentOrNull!=cycleId||event["room"]?.jsonPrimitive?.contentOrNull!=room)return@LaunchedEffect
        try{
            val base=humanLayer.bitmap
            val held=active.cache.preview(humanActor.appearance,humanActor.pose,base.width,base.height,"flower")
            check(!held.sameAs(base))
            // The explicit gift action returns to its picture, not a hidden icon.
            roomScroll.scrollTo(0)
            heldFlower=held
            delay(3000)
            heldFlower=null
            flowerReceipt=null
        }catch(e:CancellationException){throw e}
        catch(_:Exception){heldFlower=null;flowerReceipt=null;flowerIssue="花已记录；持物画面未能绘制。"}
    }
    val modelLayer=current?.layers?.singleOrNull{it.plan.actor?.role=="model"}
    val modelActor=modelLayer?.plan?.actor
    val behavior=(journalState?.get("model_behavior") as? JsonObject)?.takeIf{v->
        enabled&&v["conversation_id"]?.jsonPrimitive?.contentOrNull==sourceId&&v["model"]?.jsonPrimitive?.contentOrNull==selectedModel&&v["cycle_id"]?.jsonPrimitive?.contentOrNull==cycleId&&v["room"]?.jsonPrimitive?.contentOrNull==room&&v["appearance_id"]?.jsonPrimitive?.contentOrNull==modelActor?.appearance?.id&&v["appearance_revision"]?.jsonPrimitive?.intOrNull==visibleHousehold?.revision
    }
    var modelBehaviorBitmap by remember(current,behavior,foreground,editing){mutableStateOf<android.graphics.Bitmap?>(null)}
    var modelBehaviorPose by remember(current,behavior,foreground,editing){mutableStateOf<String?>(null)}
    var modelBehaviorProp by remember(current,behavior,foreground,editing){mutableStateOf<String?>(null)}
    var behaviorIssue by remember(current,behavior,foreground,editing){mutableStateOf(false)}
    var shortMotion by remember(current,behavior,foreground,editing){mutableStateOf("none")}
    var motionFrame by remember(current,behavior,foreground,editing){mutableIntStateOf(0)}
    var motionSampleMs by remember(current,behavior,foreground,editing){mutableIntStateOf(0)}
    // Short presentation is consumed only from a freshly completed, matching
    // room send. Reopening, switching rooms or recovering archives starts at
    // the confirmed persistent state, never at the short action.
    LaunchedEffect(current,active,behavior,foreground,editing,freshBehaviorTurn){
        if(active==null||modelLayer==null||modelActor==null||behavior==null||!foreground||editing)return@LaunchedEffect
        val pose=behavior["pose"]?.jsonPrimitive?.contentOrNull?:modelActor.pose
        val prop=behavior["prop"]?.jsonPrimitive?.contentOrNull
        val short=behavior["short"]?.jsonPrimitive?.contentOrNull
        try{
            val base=modelLayer.bitmap
            val persistent=active.cache.preview(modelActor.appearance,pose,base.width,base.height,prop)
            modelBehaviorBitmap=persistent;modelBehaviorPose=pose;modelBehaviorProp=prop
            if(short!=null&&freshBehaviorTurn!=null&&freshBehaviorTurn==behavior["source_turn_id"]?.jsonPrimitive?.contentOrNull&&consumedBehaviorId!=behavior["id"]?.jsonPrimitive?.contentOrNull){
                consumedBehaviorId=behavior["id"]?.jsonPrimitive?.contentOrNull
                RestHomeObservation.record(pageId,room,"MOTION_PREPARE")
                val reduced=!android.animation.ValueAnimator.areAnimatorsEnabled()
                val transient=active.cache.preview(modelActor.appearance,short,base.width,base.height,prop,if(reduced)null else 0)
                modelBehaviorBitmap=transient;modelBehaviorPose=short;shortMotion=if(reduced)"reduced" else "master";motionFrame=1
                if(RestHomeObservation.enabled)RestHomeObservation.record(pageId,room,"MOTION_BEGIN","mode="+shortMotion)
                try{
                    if(reduced)delay(3000)else{
                        val start=SystemClock.elapsedRealtime()
                        var sample=0
                        while(SystemClock.elapsedRealtime()-start<3000){
                            val next=(((SystemClock.elapsedRealtime()-start)/125+1)*125).toInt()
                            if(next>=3000)break
                            delay((start+next-SystemClock.elapsedRealtime()).coerceAtLeast(1))
                            if(!android.animation.ValueAnimator.areAnimatorsEnabled())break
                            if(next>sample){
                                val frame=active.cache.preview(modelActor.appearance,short,base.width,base.height,prop,next)
                                if(SystemClock.elapsedRealtime()-start>=3000)break
                                modelBehaviorBitmap=frame;motionSampleMs=next;motionFrame++;sample=next
                                if(RestHomeObservation.enabled)RestHomeObservation.record(pageId,room,"MOTION_PUBLISH","phase="+next)
                            }
                        }
                        delay((start+3000-SystemClock.elapsedRealtime()).coerceAtLeast(0))
                    }
                }finally{modelBehaviorBitmap=persistent;modelBehaviorPose=pose;shortMotion="none";motionFrame=0;motionSampleMs=0;freshBehaviorTurn=null;RestHomeObservation.record(pageId,room,"MOTION_END")}
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){behaviorIssue=true;freshBehaviorTurn=null}
    }
    var roomViewport by remember{mutableStateOf<Rect?>(null)}
    var composerRelocation by remember{mutableStateOf("not_composed")}
    // Observe IME at the page boundary, before the content's imePadding.
    // Root window insets remain authoritative even if an ancestor consumes
    // the Compose layout inset.
    val platformView=LocalView.current
    val rootComposeIme=WindowInsets.ime.getBottom(LocalDensity.current)
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()){
      val viewportHeight=maxHeight
      val viewportWidth=maxWidth
      val densityForScene=LocalDensity.current
      val viewportHeightPx=with(densityForScene){viewportHeight.roundToPx()}
      val viewportWidthPx=with(densityForScene){viewportWidth.roundToPx()}
      val actualTheme=com.elementeracoast.app.ui.theme.LocalCoastAppearance.current.preset.name
      val pageState="room="+room+";theme="+actualTheme+";size="+sceneSize.key+";canvasWidth="+width+
          ";frameWidth="+(if(current!=null)width else 0)+";canvasHeight="+canvasHeight+
          ";viewportWidth="+viewportWidthPx+";viewportHeight="+viewportHeightPx+";headerHeight="+headerHeight+
          ";scroll="+roomScroll.value+";max="+roomScroll.maxValue+";moving="+roomScroll.isScrollInProgress+
          ";relocation="+composerRelocation
      // Measure the viewport on a non-scrolling parent, not the Column
      // whose content can be taller than the available window.
      Box(Modifier.fillMaxSize().onGloballyPositioned{roomViewport=it.unclippedRootRect()}){
      Column(Modifier.fillMaxSize().verticalScroll(roomScroll).testTag("rest_home_page").semantics{
          testTagsAsResourceId=true;contentDescription="休憩箱页面"
          stateDescription=pageState
      }){
        Column(Modifier.fillMaxWidth().onSizeChanged{headerHeight=it.height}){
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            for((id,label) in rooms)FilterChip(selected=room==id,onClick={room=id;onRoomChanged(id)},
                modifier=Modifier.weight(1f).testTag("rest_home_room_"+id).semantics{testTagsAsResourceId=true},
                label={Text(label,maxLines=1,overflow=TextOverflow.Ellipsis)})
            TextButton(onClick={reload++}){Text("刷新")}
        }
        FlowRow(Modifier.fillMaxWidth().padding(horizontal=12.dp),horizontalArrangement=Arrangement.End){
            TextButton(enabled=active!=null&&furniture!=null&&!furnitureFailed,onClick={namingBase=furniture;nameDraft=RestFurniture.displayName(room,namingBase?.layout);namingRoom=room;viewIssue=null}){Text("命名")}
            TextButton(enabled=active!=null&&furniture!=null,onClick={furnitureEditing=true}){Text("布置房间")}
            TextButton(onClick={journal=true}){Text("札记与设置")}
            val baseline=householdRead as? RestHomeReadState.Ready
            TextButton(enabled=active!=null&&baseline!=null,onClick={
                val art=requireNotNull(active).art
                val saved=requireNotNull(baseline).document
                // Defaults exist only in this explicit, unsaved draft.
                val doc=saved?:RestHomeContract.initial(art.catalog,
                    art.namedAppearance("wolf",java.util.UUID.randomUUID().toString(),"默认形象"),
                    art.namedAppearance("cat",java.util.UUID.randomUUID().toString(),"我的形象"))
                wardrobe=WardrobeSession(art,RestHomeHouseholds.production(context,art.catalog),
                    RestHomeEditor(art.catalog,doc,saved?.revision?:0))
            }){Text("动物形象")}
        }
        }
        val dimensions=active?.art?.catalog?.rooms?.get(room)

        val artworkMessage=if(artError!=null)"本地原画母版读取失败；未修改形象资料。" else renderError
        val scenePhase=when{
            artError!=null->"error:catalog:"+artError
            renderCategory!=null->"error:render:"+renderCategory
            !foreground->"background"
            current!=null->"ready"
            active==null->"catalog"
            width<=0->"waiting_size"
            else->"rendering"
        }
        val readPhase=when(val read=householdRead){
            RestHomeReadState.Loading->"loading"
            is RestHomeReadState.Ready->if(read.document==null)"empty" else "saved"
            is RestHomeReadState.Unavailable->"error:"+read.reason.name
        }
        val ratio=if(dimensions!=null)(dimensions.width/dimensions.height).toFloat() else 400f/380f
        // The scroll column's first two control rows consume real height.
        // Keep the original presentation fraction whenever it fits, but cap
        // it by the remaining viewport (including the divider) in short windows.
        // The raster is still generated at the final measured pixel width.
        val headerDp=with(densityForScene){headerHeight.toDp()}
        val fitHeight=(viewportHeight-headerDp-28.dp).coerceAtLeast(1.dp)
        val sceneHeight=minOf(viewportHeight*sceneSize.fraction,fitHeight)
        val sceneWidth=minOf(viewportWidth,sceneHeight*ratio).coerceAtLeast(1.dp)
        BoxWithConstraints(Modifier.width(sceneWidth).align(Alignment.CenterHorizontally).semantics{
            contentDescription="休憩箱场景 "+room
            stateDescription="room="+room+";phase="+scenePhase+";household="+readPhase+
                ";humanEnabled="+(visibleHousehold?.humanEnabled==true)+";modelPresent="+modelPresent+
                ";furniture="+(if(furnitureFailed)"error" else if(furniture==null)"loading" else "ready")+
                ";scroll="+roomScroll.value+"/"+roomScroll.maxValue
        }.aspectRatio(ratio)
            .onSizeChanged{width=it.width;canvasHeight=it.height;RestHomeObservation.record(pageId,room,"CANVAS_SIZE","width="+it.width+" height="+it.height)}.clipToBounds(),contentAlignment=Alignment.Center){
            if(current!=null&&artworkMessage==null&&foreground){
                val drew=remember(current){java.util.concurrent.atomic.AtomicBoolean(false)}
                val observedDraw=remember(current){if(RestHomeObservation.enabled)arrayOf("")else null}
                Spacer(Modifier.fillMaxSize().pointerInput(current,furniture){detectTapGestures{tap->
                    val x=tap.x/size.width*current.plan.width;val y=tap.y/size.height*current.plan.height
                    val hit=current.layers.asReversed().map{it.plan}.firstOrNull{it.assetId!=null&&x>=it.x&&x<=it.x+it.width&&y>=it.y&&y<=it.y+it.height}
                    association=(furniture?.layout?.instances?:active?.art?.defaultInstances(room).orEmpty()).firstOrNull{it.visible&&it.id==hit?.id&&(it.association!=null||(visibleHousehold?.humanEnabled==true&&active?.art?.catalog?.furniture?.get(it.assetId)?.anchors?.isNotEmpty()==true))};associationError=null
                }}.semantics{
                    contentDescription="休憩箱画面 "+room
                    stateDescription="layers="+current.layers.size+";actors="+current.layers.count{it.plan.actor!=null}+
                        ";hits="+current.hits+";misses="+current.misses+";elapsedMs="+current.elapsedMs+
                        ";canvasWidth="+width+";canvasHeight="+canvasHeight+";cacheBytes="+current.cacheBytes+";liveCacheBytes="+(active?.cache?.retainedBytes()?:0)+
                        ";rasterPixels="+current.layers.sumOf{it.bitmap.width.toLong()*it.bitmap.height}+
                        ";planUs="+current.planNanos/1000+";sourcePaintUs="+current.paintNanos/1000+
                        ";queueUs="+current.queueNanos/1000+";prepareUs="+current.timings.prepare/1000+
                        ";primitiveUs="+current.timings.primitive/1000+";serializeUs="+current.timings.serialize/1000+
                        ";jniUs="+current.timings.jni/1000+";decodeUs="+current.timings.decode/1000+
                        ";nativeParseUs="+current.timings.parse/1000+";nativeRasterUs="+current.timings.raster/1000+
                        ";nativeEncodeUs="+current.timings.encode/1000+";heldFlower="+(if(heldFlower!=null)"flower" else "none")+";behaviorPose="+(modelBehaviorPose?:"none")+";behaviorProp="+(modelBehaviorProp?:"none")+";shortMotion="+shortMotion+";motionFrame="+motionFrame+";motionSampleMs="+motionSampleMs+";modelBody="+(modelActor?.appearance?.bodyId?:"none")+
                        current.layers.mapNotNull{layer->layer.plan.actor?.let{actor->";"+actor.role+"="+layer.plan.instanceId+"/"+actor.anchorId}}.joinToString("")
                }.drawWithCache{
                    // Geometry is invariant for a measured room frame. Keep
                    // the authored draw order and original bitmap sampling.
                    val sx=size.width/current.plan.width;val sy=size.height/current.plan.height
                    val targets=current.layers.map{layer->
                        val p=layer.plan
                        layer to android.graphics.RectF((p.x*sx).toFloat(),(p.y*sy).toFloat(),
                            ((p.x+p.width)*sx).toFloat(),((p.y+p.height)*sy).toFloat())
                    }
                    onDrawBehind{
                        drawRect(Color.White)
                        drawIntoCanvas{canvas->
                            val native=canvas.nativeCanvas
                            for((layer,rect) in targets){
                                val bitmap=if(layer===humanLayer)heldFlower?:layer.bitmap else if(layer===modelLayer)modelBehaviorBitmap?:layer.bitmap else layer.bitmap
                                if(layer.plan.mirror){
                                    val save=native.save()
                                    native.scale(-1f,1f,rect.centerX(),rect.centerY())
                                    native.drawBitmap(bitmap,null,rect,paint)
                                    native.restoreToCount(save)
                                }else native.drawBitmap(bitmap,null,rect,paint)
                            }
                        }
                        if(drew.compareAndSet(false,true)&&RestHomeObservation.enabled)RestHomeObservation.record(pageId,current.plan.room,"CANVAS_DRAWN","layers="+current.layers.size)
                        if(observedDraw!=null){
                            val signature=shortMotion+":"+motionSampleMs+":"+(modelBehaviorPose?:"none")
                            if(observedDraw[0]!=signature){
                                observedDraw[0]=signature
                                RestHomeObservation.record(pageId,current.plan.room,"MOTION_DRAW","mode="+shortMotion+";phase="+motionSampleMs+";pose="+(modelBehaviorPose?:"none"))
                            }
                        }
                    }
                })
                val target=current.layers.firstOrNull{it.plan.actor?.role=="model"}?.plan
                val effect=feedback
                if(target!=null&&effect!=null&&active!=null)RestInteractionFeedback(active.cache,effect,Modifier.align(Alignment.TopStart).offset(x=maxWidth*((target.x+target.width/2)/current.plan.width).toFloat()-16.dp,y=maxHeight*(target.y/current.plan.height).toFloat())){if(feedback==effect)feedback=null}
            }else if(artworkMessage!=null){
                Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.padding(24.dp)){
                    Text(artworkMessage,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick={reload++}){Text("重试")}
                }
            }else if(foreground){CircularProgressIndicator()}
        }
        // Snap on release, not a raster request per drag event.
        val density=LocalDensity.current
        val snapDistance=with(density){48.dp.toPx()}
        val latestSize by rememberUpdatedState(sceneSize)
        val latestDistance by rememberUpdatedState(snapDistance)
        var drag by remember{mutableFloatStateOf(0f)}
        var draggingDivider by remember{mutableStateOf(false)}
        fun target(delta:Float)=sceneSize.step(if(delta>=snapDistance)1 else if(delta<=-snapDistance)-1 else 0)
        Row(Modifier.fillMaxWidth().height(28.dp).testTag("rest_home_scene_divider").semantics{
            testTagsAsResourceId=true;contentDescription="房间画面分界线"
            stateDescription="size="+sceneSize.key+";target="+(if(draggingDivider)target(drag).key else sceneSize.key)
        }.pointerInput(viewPrefs){
            detectVerticalDragGestures(onDragStart={drag=0f;draggingDivider=true},
                onVerticalDrag={change,amount->change.consume();drag+=amount},
                onDragCancel={drag=0f;draggingDivider=false},onDragEnd={
                    val next=latestSize.step(if(drag>=latestDistance)1 else if(drag<=-latestDistance)-1 else 0)
                    if(next!=latestSize){
                        if(viewPrefs.edit().putString("scene_size",next.key).commit()){sceneSize=next;viewIssue=null}
                        else viewIssue="画面尺寸保存未确认。"
                    }
                    drag=0f;draggingDivider=false
                })
        },horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.width(28.dp).height(4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=.4f),MaterialTheme.shapes.small))
            Spacer(Modifier.width(8.dp))
            Text((if(draggingDivider)target(drag) else sceneSize).label+" · 拖动调整画面",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        viewIssue?.let{Text(it,Modifier.padding(horizontal=12.dp),style=MaterialTheme.typography.labelSmall)}
        flowerIssue?.let{Text(it,Modifier.padding(horizontal=12.dp),style=MaterialTheme.typography.labelSmall)}
        association?.let{item->Column(Modifier.padding(horizontal=12.dp)){
            val art=active?.art
            if(visibleHousehold?.humanEnabled==true&&foreground&&furniture!=null&&art!=null){
                val baseline=art.plan(room,visibleHousehold,modelPresent,furniture?.layout?.instances,modelAnchor=modelAnchor).layers.firstOrNull{it.actor?.role=="model"}
                for(anchor in art.catalog.furniture[item.assetId]?.anchors.orEmpty()){
                    if(baseline?.instanceId!=item.id||baseline.actor?.anchorId!=anchor.id)TextButton(onClick={humanAnchor=item.id to anchor.id;association=null;associationError=null}){Text("我的形象 · "+anchor.action+" · "+anchor.id)}
                }
            }
            Row{item.association?.let{k->TextButton(onClick={scope.launch{
            try{val id=item.targetId;if(id!=null)side.confirmFurnitureSource(k,id)
                association=null;onFurnitureOpen(k,id)
            }catch(e:CancellationException){throw e}catch(e:Exception){associationError="关联资料未确认；家具引用保留。"}
        }}){Text("打开 "+RestFurniture.associations.getValue(k))}};TextButton(onClick={association=null;associationError=null}){Text("取消")}}}}
        humanAnchor?.let{choice->if(current?.layers?.any{it.plan.actor?.role=="human"&&it.plan.instanceId==choice.first&&it.plan.actor?.anchorId==choice.second}==true)Text("我的形象已使用所选锚点（本地动作）",style=MaterialTheme.typography.labelSmall)}
        if(behaviorIssue)Text("模型动作已记录；画面绘制未确认。",style=MaterialTheme.typography.labelSmall)
        if(modelAnchor!=null&&current?.layers?.any{it.plan.actor?.role=="model"&&it.plan.instanceId==modelAnchor.first&&it.plan.actor?.anchorId==modelAnchor.second}==true)Text("模型已使用锚点 · "+modelAnchor.second,style=MaterialTheme.typography.labelSmall)
        else if(selectedRoom!=null&&selectedRoom!=room)Text("模型在 "+(rooms.find{it.first==selectedRoom}?.second?:selectedRoom),style=MaterialTheme.typography.labelSmall)
        associationError?.let{Text(it,style=MaterialTheme.typography.labelSmall)}
        if(furnitureFailed){
            Text("在线或本机保存的家具布置未能确认；当前画面仅为原始母版。",style=MaterialTheme.typography.labelSmall)
            TextButton(onClick={reload++}){Text("重新读取家具布置")}
        }
        val status=when{
            artError!=null->"error:catalog:"+artError
            renderCategory!=null->"error:render:"+renderCategory
            !foreground->"background"
            current!=null->"ready:"+room+";household="+when(val read=householdRead){
                RestHomeReadState.Loading->"loading"
                is RestHomeReadState.Ready->if(read.document==null)"empty" else "saved"
                is RestHomeReadState.Unavailable->"error:"+read.reason.name
            }
            active==null->"catalog"
            width<=0->"waiting_size"
            else->"rendering:"+room
        }
        Box(Modifier.semantics{contentDescription="休憩箱状态";stateDescription=status}){
            Column(Modifier.padding(16.dp)){
                if(artworkMessage!=null)Text("原画载入失败",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                else if(current==null)Text("正在载入原画",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(active!=null)when(val read=householdRead){
                    RestHomeReadState.Loading->Text("正在读取形象库；尚未确认是否有保存的形象。",style=MaterialTheme.typography.bodySmall)
                    is RestHomeReadState.Ready->{
                        if(current!=null)Text(
                            if(read.document==null)"还没有保存的形象；此处只显示原画房间。" else if(modelPresent)"已存形象 · 模型在箱内" else "已存形象 · 模型未在箱内或状态未确认",
                            style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    is RestHomeReadState.Unavailable->{
                        Text(read.reason.label+"；形象库状态未确认，未写入默认资料。",style=MaterialTheme.typography.bodySmall)
                        if(current!=null)Text("仍可浏览 APK 内置原画房间。",style=MaterialTheme.typography.bodySmall)
                        TextButton(onClick={retryHousehold++}){Text("重试形象库")}
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            val cid=cycle?.get("id")?.jsonPrimitive?.contentOrNull
            when{
                journalFailed->{
                    Text("休憩状态未能读取；不显示未经确认的模型身体，也不会发送相处或召回消息。")
                    TextButton(onClick={journalRetry++}){Text("重试休憩状态")}
                }
                journalState==null->Text("正在确认休憩状态…")
                !enabled->Text(if(cycle!=null)"休憩已暂停，周期保留。" else "休憩箱已关闭。")
                cycle==null->Text("模型在箱外；可布置或换装。")
                else->{
                    Text("休憩中 · 情绪 "+cycle["initial_emotion"]?.jsonPrimitive?.contentOrNull.orEmpty()+" · 精力 "+cycle["initial_energy"]?.jsonPrimitive?.contentOrNull.orEmpty())
                    Text("入箱原因："+cycle["reason"]?.jsonPrimitive?.contentOrNull.orEmpty(),style=MaterialTheme.typography.bodySmall)
                }
            }
            if(enabled&&cid!=null){
                Text(if(sourceId.isBlank())"请先打开一个普通聊天或无线电波窗口作为相处来源。" else "相处来源："+sourceTitle,style=MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    FilterChip(selected=!recall,onClick={recall=false},label={Text("箱内相处")})
                    FilterChip(selected=recall,onClick={recall=true},label={Text("主动召回")})
                }
                var composerFocused by remember{mutableStateOf(false)}
                var composerCoordinates by remember{mutableStateOf<LayoutCoordinates?>(null)}
                var composerHeight by remember{mutableIntStateOf(0)}
                val gap=with(LocalDensity.current){6.dp.toPx()}
                // One correction per focused viewport/layout change. Both
                // rectangles are full measured bounds in root coordinates.
                // Wait for the native focus relocation to settle, then use
                // the existing scroll state's bounded range. Scroll position
                // is not an effect key: user scrolling never restarts it.
                LaunchedEffect(composerFocused,rootComposeIme,viewportHeight,roomViewport,composerHeight){
                    withFrameNanos{}
                    val rootInsets=ViewCompat.getRootWindowInsets(platformView)
                    val rawIme=rootInsets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom
                    val imeVisible=rootInsets?.isVisible(WindowInsetsCompat.Type.ime())==true
                    val signals="focus="+composerFocused+",composeIme="+rootComposeIme+
                        ",rootIme="+(rawIme?:-1)+",imeVisible="+imeVisible+",height="+composerHeight
                    composerRelocation=signals
                    if(!composerFocused){composerRelocation=signals+",reason=not_focused";return@LaunchedEffect}
                    if(!imeVisible||rawIme==null||rawIme<=0){composerRelocation=signals+",reason=no_root_ime";return@LaunchedEffect}
                    val viewport=roomViewport
                    if(viewport==null||composerHeight<=0||viewport.height<=0f){
                        composerRelocation=signals+",reason=await_layout";return@LaunchedEffect
                    }
                    // Read the live, attached coordinates after the built-in
                    // field scroll has settled. No clipping or cached rect.
                    composerRelocation=signals+",reason=await_settle"
                    val coordinates=snapshotFlow{
                        composerCoordinates?.takeIf{it.isAttached&&!roomScroll.isScrollInProgress}
                    }.first{it!=null}?:return@LaunchedEffect
                    withFrameNanos{}
                    if(!coordinates.isAttached||roomScroll.isScrollInProgress){
                        composerRelocation=signals+",reason=layout_or_user_scroll_changed";return@LaunchedEffect
                    }
                    val field=coordinates.unclippedRootRect()
                    val from=roomScroll.value
                    val delta=when{
                        field.bottom>viewport.bottom-gap->ceil(field.bottom-(viewport.bottom-gap)).toInt()
                        field.top<viewport.top+gap->floor(field.top-(viewport.top+gap)).toInt()
                        else->0
                    }
                    val target=(from+delta).coerceIn(0,roomScroll.maxValue)
                    val requested=signals+",field="+field.top.toInt()+":"+field.bottom.toInt()+
                        ",viewport="+viewport.top.toInt()+":"+viewport.bottom.toInt()+",from="+from+",target="+target
                    composerRelocation=requested
                    if(target!=from)roomScroll.scrollTo(target)
                    composerRelocation=requested+",actual="+roomScroll.value
                }
                OutlinedTextField(text,{text=it},label={Text(if(recall)"给模型的召回消息" else "给模型的相处消息")},
                    modifier=Modifier.fillMaxWidth().onFocusChanged{composerFocused=it.hasFocus}
                    .onGloballyPositioned{
                        composerCoordinates=it;composerHeight=it.size.height
                    }
                        .testTag("rest_home_composer").semantics{testTagsAsResourceId=true})
                Text("沿来源窗口正常模型调用；召回不会由人直接关闭周期。",style=MaterialTheme.typography.labelSmall)
                Button(enabled=!busy&&!journalFailed&&sourceId.isNotBlank()&&text.isNotBlank(),onClick={submitted=text to currentLogs.mapNotNull{it["turn_id"]?.jsonPrimitive?.contentOrNull}.toSet();onSend(text,sourceId,cid,if(recall)"recall" else "visit"){acceptedTurn->freshBehaviorTurn=acceptedTurn;RestHomeObservation.record(pageId,room,"ORDINARY_ACCEPTED")}},modifier=Modifier.testTag("rest_home_send").semantics{testTagsAsResourceId=true}){Text(if(busy)"来源窗口正在回复" else "发送相处消息")}
                if(busy)Text("正在沿来源窗口正常聊天；完成后显示已保存的回复。",style=MaterialTheme.typography.labelSmall)
                if(foreground&&!journalFailed&&active!=null&&current?.layers?.any{it.plan.actor?.role=="model"}==true&&sourceId.isNotBlank()&&selectedModel.isNotBlank())
                    RestInteractionPanel(journalRepo,active.cache,sourceId,selectedModel,cid,room,busy,canHoldFlower=canHoldFlower,onHeldFlower={flowerIssue=null;flowerReceipt=it}){feedback=it}
            }
            if(logFailed)Text("相处记录读取未确认；原消息未被修改。")
            for(log in if(journalState!=null&&!journalFailed&&!logFailed)currentLogs.takeLast(3) else emptyList()){
                for(m in (log["messages"] as? JsonArray)?.map{it.jsonObject}.orEmpty()){
                    Text((if(m["role"]?.jsonPrimitive?.content=="user")"小寒：" else "模型：")+m["content"]?.jsonPrimitive?.contentOrNull.orEmpty())
                    (m["source_target"] as? JsonObject)?.let{com.elementeracoast.app.core.model.ChatSearchHit.fromJson(it)}?.let{hit->TextButton(onClick={onOpenSource(hit)}){Text("回到原消息")}}
                }
            }
        }
    }
    }
  }
}
