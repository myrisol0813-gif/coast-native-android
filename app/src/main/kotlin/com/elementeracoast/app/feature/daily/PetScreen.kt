package com.elementeracoast.app.feature.daily

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import com.elementeracoast.app.core.model.RestHomeContract
import com.elementeracoast.app.feature.daily.resthome.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class HomeSession(val art:RestHomeArtwork,val household:RestHomeContract.Household?,val cache:RestHomeRenderCache,val catalogMs:Long,val householdMs:Long)

@Composable
internal fun PetScreen() {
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
    var room by remember{mutableStateOf("living")}
    var reload by remember{mutableIntStateOf(0)}
    var session by remember{mutableStateOf<HomeSession?>(null)}
    var error by remember{mutableStateOf<String?>(null)}
    var errorCategory by remember{mutableStateOf<String?>(null)}
    var loadStage by remember{mutableStateOf("catalog")}
    var frame by remember{mutableStateOf<RestHomeRenderCache.Frame?>(null)}
    var width by remember{mutableIntStateOf(0)}
    val paint=remember{android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)}
    // Cancel reads on leaving/background and discard the whole page-owned cache.
    LaunchedEffect(reload,foreground){
        if(!foreground){RestHomeObservation.record(pageId,"none","BACKGROUND");return@LaunchedEffect}
        error=null;errorCategory=null;loadStage="catalog"
        RestHomeObservation.record(pageId,"none","CATALOG_START")
        session?.cache?.close();session=null;frame=null
        try{
            val start=SystemClock.elapsedRealtime()
            val art=withContext(Dispatchers.IO){RestHomeArtwork(context)}
            val catalogMs=SystemClock.elapsedRealtime()-start
            loadStage="household"
            RestHomeObservation.record(pageId,"none","CATALOG_DONE","elapsedMs="+catalogMs)
            val readStart=SystemClock.elapsedRealtime()
            val household=RestHomeHouseholds.production(context,art.catalog).read()
            session=HomeSession(art,household,RestHomeRenderCache(art),catalogMs,SystemClock.elapsedRealtime()-readStart)
            loadStage="loaded"
            RestHomeObservation.record(pageId,"none","HOUSEHOLD_DONE","elapsedMs="+(SystemClock.elapsedRealtime()-readStart))
        }catch(e:CancellationException){RestHomeObservation.record(pageId,"none","LOAD_CANCELLED");throw e}
        catch(e:Exception){errorCategory=RestHomeObservation.category(e);error="形象库或母版读取失败；未写入默认资料。"
            RestHomeObservation.record(pageId,"none","LOAD_ERROR","phase="+loadStage+" category="+errorCategory)}
    }
    val active=session
    DisposableEffect(active){onDispose{active?.cache?.close()}}
    LaunchedEffect(active,room,width,foreground){
        frame=null
        if(active==null||width<=0||!foreground)return@LaunchedEffect
        error=null;errorCategory=null
        val requestRoom=room
        RestHomeObservation.record(pageId,requestRoom,"RENDER_START","width="+width)
        try{
            val rendered=active.cache.render(requestRoom,active.household,width){stage,index->
                RestHomeObservation.record(pageId,requestRoom,stage,"index="+index)
            }
            frame=rendered
            RestHomeObservation.record(pageId,requestRoom,"FRAME_READY","catalogMs="+active.catalogMs+";householdMs="+active.householdMs+";"+rendered.metrics())
        }catch(e:CancellationException){RestHomeObservation.record(pageId,requestRoom,"RENDER_CANCELLED");throw e}
        catch(e:Exception){errorCategory=RestHomeObservation.category(e)
            RestHomeObservation.record(pageId,requestRoom,"RENDER_ERROR","category="+errorCategory)
            error=if(active.household?.appearances?.any{it.badge!="none"}==true)
            "当前版本尚未包含未核准的徽章素材；原形象没有被修改。"
        else "原画暂时无法绘制；没有省略图层或替换形象。"}
        catch(e:LinkageError){errorCategory=RestHomeObservation.category(e);RestHomeObservation.record(pageId,requestRoom,"RENDER_ERROR","category="+errorCategory);error="原生绘制库不可用；未使用降质替代。"}
    }
    val rooms=listOf("living" to "客厅","study" to "书房","bedroom" to "卧室")
    Column(Modifier.fillMaxSize()){
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            for((id,label) in rooms)FilterChip(selected=room==id,onClick={room=id},label={Text(label)})
            Spacer(Modifier.weight(1f))
            TextButton(onClick={reload++}){Text("刷新")}
        }
        val dimensions=active?.art?.catalog?.rooms?.get(room)
        val current=frame?.takeIf{it.plan.room==room}
        Box(Modifier.fillMaxWidth().aspectRatio(if(dimensions!=null)(dimensions.width/dimensions.height).toFloat() else 400f/380f)
            .onSizeChanged{width=it.width;RestHomeObservation.record(pageId,room,"CANVAS_SIZE","width="+it.width+" height="+it.height)}.clipToBounds(),contentAlignment=Alignment.Center){
            if(current!=null&&error==null&&foreground){
                val drew=remember(current){java.util.concurrent.atomic.AtomicBoolean(false)}
                Canvas(Modifier.fillMaxSize().semantics{
                    contentDescription="休憩箱画面 "+room
                    stateDescription="layers="+current.layers.size+";actors="+current.layers.count{it.plan.actor!=null}+
                        ";hits="+current.hits+";misses="+current.misses+";elapsedMs="+current.elapsedMs
                }){
                    val sx=size.width/current.plan.width;val sy=size.height/current.plan.height
                    drawRect(Color.White)
                    drawIntoCanvas{canvas->
                        val native=canvas.nativeCanvas
                        for(layer in current.layers){
                            val p=layer.plan
                            val rect=android.graphics.RectF((p.x*sx).toFloat(),(p.y*sy).toFloat(),
                                ((p.x+p.width)*sx).toFloat(),((p.y+p.height)*sy).toFloat())
                            val save=native.save()
                            if(p.mirror)native.scale(-1f,1f,rect.centerX(),rect.centerY())
                            native.drawBitmap(layer.bitmap,null,rect,paint)
                            native.restoreToCount(save)
                        }
                    }
                    if(drew.compareAndSet(false,true))RestHomeObservation.record(pageId,current.plan.room,"CANVAS_DRAWN","layers="+current.layers.size)
                }
            }else if(error!=null){
                Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.padding(24.dp)){
                    Text(error.orEmpty(),color=MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick={reload++}){Text("重试")}
                }
            }else if(foreground){CircularProgressIndicator()}
        }
        val status=when{
            errorCategory!=null->"error:"+errorCategory
            !foreground->"background"
            current!=null->"ready:"+room
            active==null->loadStage
            width<=0->"waiting_size"
            else->"rendering:"+room
        }
        Box(Modifier.semantics{contentDescription="休憩箱状态";stateDescription=status}){
        if(current!=null&&active?.household==null)Text("还没有保存的形象；此处只显示原画房间。",Modifier.padding(16.dp),style=MaterialTheme.typography.bodySmall)
        else if(current!=null)Text("已存形象 · 静态布景",Modifier.padding(16.dp),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        else Text(if(error!=null)"原画载入失败" else "正在载入原画",Modifier.padding(16.dp),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
