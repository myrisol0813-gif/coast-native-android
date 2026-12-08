package com.elementeracoast.app.feature.daily.resthome

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.compose.foundation.Image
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

internal data class DesktopPetPreferences(val enabled:Boolean=false,val activity:Boolean=true)
private fun preferences(context:Context)=context.getSharedPreferences("coast_desktop_pet_v1",Context.MODE_PRIVATE)
private fun SharedPreferences.petValue()=DesktopPetPreferences(getBoolean("enabled",false),getBoolean("activity",true))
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
@Composable internal fun DesktopPetSettings(){
    val context=LocalContext.current.applicationContext
    val prefs=remember(context){preferences(context)}
    val value=rememberDesktopPetPreferences()
    Text("桌宠 · 本设备",style=MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text("应用内桌宠",Modifier.weight(1f))
        Switch(value.enabled,{prefs.edit().putBoolean("enabled",it).apply()})
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text("显示真实前台活动",Modifier.weight(1f))
        Switch(value.activity,{prefs.edit().putBoolean("activity",it).apply()})
    }
    Text("关闭呈现不会修改休憩周期；不读取键入正文。",style=MaterialTheme.typography.labelSmall)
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
private data class PetFrame(val mode:String,val model:Bitmap,val human:Bitmap?,val door:Bitmap?,val keyboard:Bitmap,val ball:Bitmap,val paper:Bitmap,val humanBall:Boolean,val cache:RestHomeRenderCache)

/** Foreground presentation only, from the same owner repositories.
 * Reserved lane avoids covering messages or composer. */
@Composable internal fun DesktopPetBar(localMode:Boolean,activity:Boolean,typing:Boolean,phase:String?,sourceId:String,model:String,modelBusy:Boolean,onVisit:()->Unit){
    val context=LocalContext.current.applicationContext
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val pixels=with(LocalDensity.current){64.dp.roundToPx()}.coerceIn(1,256)
    var frame by remember(localMode,pixels){mutableStateOf<PetFrame?>(null)}
    LaunchedEffect(context,lifecycle,localMode,pixels){
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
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
                            frame=if(mode==null||household==null)null else {
                                val model=household.appearances.first{it.id==household.bindings["model"]}
                                val human=if(household.humanEnabled)household.appearances.first{it.id==household.bindings["human"]}else null
                                suspend fun draw(a:com.elementeracoast.app.core.model.RestHomeContract.Appearance)=cache.preview(a,"idle",pixels,pixels)
                                PetFrame(mode,draw(model),human?.let{draw(it)},if(mode=="door")cache.interactionIcon("door",pixels)else null,
                                    cache.interactionIcon("keyboard",pixels),cache.interactionIcon("ball",pixels),cache.interactionIcon("paper",pixels),
                                    human?.bodyId in setOf("snake","bird","penguin"),cache)
                            }
                        }catch(e:CancellationException){throw e}catch(_:Exception){frame=null}
                        delay(12000)
                    }
                }finally{cache.close()}
            }catch(e:CancellationException){throw e}catch(_:Exception){frame=null}
            finally{frame=null}
        }
    }
    val f=frame?:return
    var menu by remember(f.mode,sourceId,model){mutableStateOf(false)}
    val journal=remember(context,localMode){RestJournalRepository.production(context)}
    if(menu&&f.mode=="pet")AlertDialog(onDismissRequest={menu=false},title={Text("桌宠互动")},text={
        Column(Modifier.verticalScroll(rememberScrollState())){
            if(sourceId.isNotBlank()&&model.isNotBlank())RestInteractionPanel(journal,f.cache,sourceId,model,null,"outside",modelBusy){}
            else Text("请先打开自己的普通聊天或无线电波窗口。")
        }
    },confirmButton={TextButton(onClick={menu=false}){Text("关闭")}},dismissButton={TextButton(onClick={menu=false;onVisit()}){Text("回家")}})
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal=12.dp),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically){
        if(activity&&typing&&f.human!=null){
            Image((if(f.humanBall)f.ball else f.keyboard).asImageBitmap(),"本应用输入活动",Modifier.size(26.dp),contentScale=ContentScale.Fit)
        }
        f.human?.let{Image(it.asImageBitmap(),"我的形象",Modifier.size(58.dp),contentScale=ContentScale.Fit)}
        if(activity&&f.mode=="pet"&&phase in setOf("waiting","output")){
            Image(f.paper.asImageBitmap(),if(phase=="output")"正在输出" else "正在等待回复",Modifier.size(26.dp),contentScale=ContentScale.Fit)
        }
        Box(Modifier.size(64.dp).clickable{if(f.mode=="door")onVisit() else menu=true},contentAlignment=Alignment.Center){
            f.door?.let{Image(it.asImageBitmap(),"休憩中 · 点击探望",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)}
            Image(f.model.asImageBitmap(),if(f.mode=="door")"箱内形象" else "桌宠 · 回家",Modifier.size(if(f.mode=="door")34.dp else 60.dp),contentScale=ContentScale.Fit)
        }
    }
}
