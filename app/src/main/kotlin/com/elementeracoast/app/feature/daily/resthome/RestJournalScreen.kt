package com.elementeracoast.app.feature.daily.resthome

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.elementeracoast.app.core.auth.AndroidKeystoreAuthStore
import com.elementeracoast.app.core.local.*
import com.elementeracoast.app.core.model.ChatSearchHit
import com.elementeracoast.app.core.network.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.time.Instant

/** Online workspace uses the owner API, local workspace uses its own durable journal. */
internal class RestJournalRepository(private val local:LocalPersistence?,private val api:CoastApiClient?,private val master:()->com.elementeracoast.app.core.model.RestHomeMasterCatalog.Loaded?={null}){
    suspend fun state(cid:String="",model:String="",room:String="")=withContext(Dispatchers.IO){
        val scoped=cid.isNotBlank()&&model.isNotBlank()&&room.isNotBlank()
        local?.readConsistent{val j=LocalRestJournal(it,master());if(scoped)j.settings(cid,model,room)else j.settings()}?:if(scoped)requireNotNull(api).getRestJournal("",mapOf("conversation_id" to cid,"model" to model,"room" to room))else requireNotNull(api).getRestJournal()
    }
    suspend fun save(expected:Int,v:LocalRestJournal.Settings)=withContext(Dispatchers.IO){
        local?.let{LocalRestJournal(it,master()).saveSettings(expected,v)}?:requireNotNull(api).putRestJournalSettings(expected,LocalRestJournal.json.encodeToJsonElement(LocalRestJournal.Settings.serializer(),v).jsonObject)
    }
    suspend fun notes(kind:String,q:String,cursor:Long?,limit:Int,cycle:String?=null)=withContext(Dispatchers.IO){
        val args=buildJsonObject{put("kind",kind);if(q.isNotBlank())put("query",q);cursor?.let{put("cursor",it)};put("limit",limit);cycle?.let{put("cycle_id",it)}}
        local?.readConsistent{LocalRestJournal(it).notes(args)}?:requireNotNull(api).getRestJournal("/notes",args.mapValues{it.value.jsonPrimitive.content})
    }
    suspend fun evidence(id:String):JsonObject?=withContext(Dispatchers.IO){
        val args=buildJsonObject{put("note_id",id);put("limit",1)}
        val response=local?.readConsistent{LocalRestJournal(it).notes(args)}?:requireNotNull(api).getRestJournal("/notes",mapOf("note_id" to id,"limit" to "1"))
        require(response["ok"]?.jsonPrimitive?.booleanOrNull==true)
        response.getValue("items").jsonArray.singleOrNull()?.jsonObject?.takeIf{it["id"]?.jsonPrimitive?.content==id}
    }
    suspend fun cycles(cursor:Long?=null)=withContext(Dispatchers.IO){
        local?.readConsistent{LocalRestJournal(it).cycles(cursor)}?:requireNotNull(api).getRestJournal("/cycles",buildMap{put("limit","20");cursor?.let{put("cursor",it.toString())}})
    }
    suspend fun events(cid:String,cycle:String?,model:String)=withContext(Dispatchers.IO){
        local?.readConsistent{LocalRestJournal(it).events(cid,cycle,model)}?:requireNotNull(api).getRestJournal("/events",buildMap{put("conversation_id",cid);cycle?.let{put("cycle_id",it)};put("model",model);put("limit","20")})
    }
    suspend fun addEvent(event:JsonObject)=withContext(Dispatchers.IO){
        local?.let{LocalRestJournal(it).addEvent(event)}?:requireNotNull(api).postRestJournalEvent(event)
    }
    companion object{
        fun production(context:Context):RestJournalRepository{
            val app=context.applicationContext;val config=CoastApiConfig.production()
            return if(config.localTransport!=null){val store=NativeWorkspace.persistence(app);RestJournalRepository(store,null){NativeWorkspace.masterFor(store)}}
                else RestJournalRepository(null,CoastApiClient(config,CoastHttpClient(config,AndroidKeystoreAuthStore(app)).client))
        }
    }
}
private fun JsonObject.field(key:String)=this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
private fun JsonObject.rows()=getValue("items").jsonArray.map{it.jsonObject}
private fun JsonObject.cursor()=this["next_cursor"]?.jsonPrimitive?.longOrNull
private fun time(raw:String)=raw.toLongOrNull()?.let{Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().toString().replace('T',' ').take(16)}.orEmpty()
private val titles=mapOf("ordinary" to "普通摘录","enter" to "入箱","leave" to "离箱","extra" to "箱内札记")

@Composable internal fun RestJournalScreen(repository:RestJournalRepository,onClose:()->Unit,onOpenSource:(ChatSearchHit)->Unit){
    val scope=rememberCoroutineScope()
    var state by remember{mutableStateOf<JsonObject?>(null)}
    var settings by remember{mutableStateOf<LocalRestJournal.Settings?>(null)}
    var notes by remember{mutableStateOf<List<JsonObject>>(emptyList())}
    var logs by remember{mutableStateOf<List<JsonObject>>(emptyList())}
    var cycles by remember{mutableStateOf<List<JsonObject>>(emptyList())}
    var cursor by remember{mutableStateOf<Long?>(null)}
    var cycleCursor by remember{mutableStateOf<Long?>(null)}
    var kind by remember{mutableStateOf("all")}
    var query by remember{mutableStateOf("")}
    var appliedQuery by remember{mutableStateOf("")}
    var cycle by remember{mutableStateOf<String?>(null)}
    var page by remember{mutableStateOf("notes")}
    var issue by remember{mutableStateOf("正在读取札记…")}
    var busy by remember{mutableStateOf(false)}
    var load by remember{mutableIntStateOf(0)}
    var showPet by remember{mutableStateOf(false)}
    var showTiming by remember{mutableStateOf(false)}
    var editing by remember{mutableStateOf(false)}
    var saving by remember{mutableStateOf(false)}
    BackHandler(enabled=!saving){if(editing){settings=state?.let{LocalRestJournal.json.decodeFromJsonElement(LocalRestJournal.Settings.serializer(),it.getValue("settings"))};editing=false}else onClose()}
    LaunchedEffect(repository,load){
        try{
            val x=repository.state();require(x["ok"]?.jsonPrimitive?.booleanOrNull==true)
            state=x;settings=LocalRestJournal.json.decodeFromJsonElement(LocalRestJournal.Settings.serializer(),x.getValue("settings"))
            val c=repository.cycles();cycles=c.rows();cycleCursor=c.cursor();issue=""
        }catch(e:CancellationException){throw e}catch(e:Exception){issue="札记状态读取未确认；未写入默认设置。"}
    }
    LaunchedEffect(repository,state?.field("revision"),kind,appliedQuery,cycle,load){
        val cfg=settings?:return@LaunchedEffect
        busy=true
        try{val result=repository.notes(kind,appliedQuery,null,cfg.read_limit,cycle);notes=result.rows();logs=(result["cycle_logs"] as? JsonArray)?.map{it.jsonObject}.orEmpty();cursor=result.cursor();issue=""}
        catch(e:CancellationException){throw e}catch(e:Exception){issue="札记读取失败；请重试。"}
        finally{busy=false}
    }
    Column(Modifier.fillMaxSize().padding(horizontal=12.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            TextButton(enabled=!saving,onClick={if(editing){settings=state?.let{LocalRestJournal.json.decodeFromJsonElement(LocalRestJournal.Settings.serializer(),it.getValue("settings"))};editing=false}else onClose()}){Text("返回")}
            Spacer(Modifier.weight(1f))
            TextButton(enabled=state!=null&&!saving,onClick={editing=!editing}){Text(if(editing)"历史" else "设置")}
            TextButton(enabled=!saving&&!busy,onClick={load++}){Text("刷新")}
        }
        if(issue.isNotBlank())Text(issue,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        if(editing){
            settings?.let{cfg->
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    item{
                        Text("休憩与普通摘录",style=MaterialTheme.typography.titleMedium)
                        JournalToggle("自主出入箱",cfg.rest_enabled,!saving){settings=cfg.copy(rest_enabled=it)}
                        JournalToggle("普通摘录",cfg.excerpt_enabled,!saving){settings=cfg.copy(excerpt_enabled=it)}
                        JournalToggle("关闭休憩后仍允许读取历史",cfg.rest_history,!saving){settings=cfg.copy(rest_history=it)}
                        JournalToggle("关闭摘录后仍允许读取历史",cfg.excerpt_history,!saving){settings=cfg.copy(excerpt_history=it)}
                        TextButton(onClick={showTiming=!showTiming}){Text(if(showTiming)"收起轮次与读取条数" else "轮次与读取条数")}
                        if(showTiming){
                        JournalNumber("普通摘录最短轮次",cfg.excerpt_min,false,!saving){settings=cfg.copy(excerpt_min=it?:cfg.excerpt_min)}
                        JournalNumber("普通摘录最晚轮次",cfg.excerpt_max,false,!saving){settings=cfg.copy(excerpt_max=it?:cfg.excerpt_max)}
                        JournalNumber("默认读取条数（1–20）",cfg.read_limit,false,!saving){settings=cfg.copy(read_limit=it?:cfg.read_limit)}
                        JournalNumber("入箱最短轮次（可空）",cfg.enter_min,true,!saving){settings=cfg.copy(enter_min=it)}
                        JournalNumber("入箱最晚轮次（可空）",cfg.enter_max,true,!saving){settings=cfg.copy(enter_max=it)}
                        JournalNumber("离箱最短轮次（可空）",cfg.leave_min,true,!saving){settings=cfg.copy(leave_min=it)}
                        JournalNumber("离箱最晚轮次（可空）",cfg.leave_max,true,!saving){settings=cfg.copy(leave_max=it)}
                        }
                        Text("关闭时冻结计数，不删除历史或自动改变周期。仅在普通调用内提醒，不额外调用模型。",style=MaterialTheme.typography.labelSmall)
                    }
                    item{
                        HorizontalDivider()
                        TextButton(onClick={showPet=!showPet}){Text(if(showPet)"收起桌宠设置" else "桌宠设置 · 本机即时生效")}
                        if(showPet)DesktopPetSettings()
                    }
                }
                Button(enabled=!saving&&runCatching{cfg.checked()}.isSuccess,onClick={
                    saving=true;scope.launch{
                        try{val x=repository.save(requireNotNull(state).getValue("revision").jsonPrimitive.int,cfg)
                            require(x["ok"]?.jsonPrimitive?.booleanOrNull==true)
                            state=x;settings=LocalRestJournal.json.decodeFromJsonElement(LocalRestJournal.Settings.serializer(),x.getValue("settings"));editing=false;issue="设置已确认保存。"}
                        catch(e:CancellationException){throw e}catch(e:Exception){issue="设置保存未确认；草稿仍保留。"}
                        finally{saving=false}
                    }
                },modifier=Modifier.fillMaxWidth()){Text("确认保存设置")}
            }
        }else{
            val active=state?.get("active_cycle") as? JsonObject
            Text(if(state==null)"周期状态尚未确认" else if(active==null)"无活跃周期" else "休憩中 · 情绪 "+active.field("initial_emotion")+" · 精力 "+active.field("initial_energy"),style=MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                FilterChip(selected=page=="notes",onClick={page="notes"},label={Text("札记")})
                FilterChip(selected=page=="cycles",onClick={page="cycles"},label={Text("周期")})
            }
            if(page=="notes"){
                Row(verticalAlignment=Alignment.CenterVertically){
                    OutlinedTextField(query,{if(it.length<=100)query=it},label={Text("搜索原文")},singleLine=true,modifier=Modifier.weight(1f))
                    if(query.isNotBlank()||appliedQuery.isNotEmpty())TextButton(onClick={query="";appliedQuery=""}){Text("清除")}
                    TextButton(onClick={appliedQuery=query.trim()}){Text("搜索")}
                }
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    for((id,label) in listOf("all" to "全部","ordinary" to "普通","transition" to "出入箱"))FilterChip(selected=kind==id,onClick={kind=id},label={Text(label)},modifier=Modifier.weight(1f))
                }
                cycle?.let{TextButton(onClick={cycle=null}){Text("取消周期筛选")}}
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(vertical=8.dp)){
                    if(cycle!=null){
                        item{Text("相处记录 · 最近20轮（原消息引用）",style=MaterialTheme.typography.titleSmall)}
                        items(logs,key={it.field("conversation_id")+":"+it.field("turn_id")}){log->
                            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                Text((if(log.field("kind")=="recall")"主动召回" else "箱内相处")+" · "+log.field("model"),style=MaterialTheme.typography.labelSmall)
                                val messages=(log["messages"] as? JsonArray)?.map{it.jsonObject}.orEmpty()
                                if(messages.isEmpty())Text("原消息已不可定位；保留轮次引用。")
                                for(m in messages){
                                    Text(if(m.field("role")=="user")"小寒" else "模型",style=MaterialTheme.typography.labelSmall)
                                    Text(m.field("content"))
                                    (m["source_target"] as? JsonObject)?.let{ChatSearchHit.fromJson(it)}?.let{hit->TextButton(onClick={onOpenSource(hit)}){Text("回到原消息")}}
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                    items(notes,key={it.field("id")}){n->
                        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Text((titles[n.field("kind")]?:n.field("kind"))+if(n.field("ordinary")=="1"&&n.field("kind")!="ordinary")" · 同时计普通摘录" else "",style=MaterialTheme.typography.labelLarge)
                            Text(time(n.field("created_at"))+" · "+n.field("model"),style=MaterialTheme.typography.labelSmall)
                            Text(n.field("conversation_title"),style=MaterialTheme.typography.labelSmall)
                            Text(n.field("body"))
                            val source=(n["source_target"] as? JsonObject)?.let{ChatSearchHit.fromJson(it)}
                            if(source!=null)TextButton(onClick={onOpenSource(source)}){Text("回到原消息")}
                            else Text("原消息位置未确认",style=MaterialTheme.typography.labelSmall)
                            HorizontalDivider()
                        }
                    }
                    if(notes.isEmpty()&&!busy)item{Text("没有符合条件的札记。")}
                    if(cursor!=null)item{TextButton(enabled=!busy,onClick={
                        val next=cursor;val k=kind;val q=appliedQuery;val c=cycle
                        busy=true;scope.launch{try{val x=repository.notes(k,q,next,settings?.read_limit?:5,c);if(kind==k&&appliedQuery==q&&cycle==c){notes=notes+x.rows();cursor=x.cursor()}}
                            catch(e:CancellationException){throw e}catch(e:Exception){issue="更多札记读取失败。"}finally{busy=false}}
                    }){Text("更多札记")}}
                }
            }else{
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    items(cycles,key={it.field("id")}){c->
                        Text(if(c.field("ended_at").isBlank())"当前休憩" else "已离箱",style=MaterialTheme.typography.titleSmall)
                        Text(time(c.field("started_at"))+" — "+time(c.field("ended_at")),style=MaterialTheme.typography.labelSmall)
                        Text("入箱："+c.field("reason")+"\n情绪 "+c.field("initial_emotion")+" · 精力 "+c.field("initial_energy"))
                        if(c.field("ended_at").isNotBlank())Text("离箱："+c.field("final_reason")+"\n情绪 "+c.field("final_emotion")+" · 精力 "+c.field("final_energy"))
                        TextButton(onClick={cycle=c.field("id");kind="all";page="notes"}){Text("查看本周期原文")}
                        HorizontalDivider()
                    }
                    if(cycles.isEmpty())item{Text("尚无休憩周期。")}
                    if(cycleCursor!=null)item{TextButton(enabled=!busy,onClick={busy=true;scope.launch{
                        try{val x=repository.cycles(cycleCursor);cycles=cycles+x.rows();cycleCursor=x.cursor()}
                        catch(e:CancellationException){throw e}catch(e:Exception){issue="周期读取失败。"}finally{busy=false}
                    }}){Text("更多周期")}}
                }
            }
        }
    }
}
@Composable private fun JournalToggle(title:String,value:Boolean,enabled:Boolean,change:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(title,Modifier.weight(1f));Switch(value,change,enabled=enabled)}
}
@Composable private fun JournalNumber(title:String,value:Int?,nullable:Boolean,enabled:Boolean,change:(Int?)->Unit){
    var raw by remember{mutableStateOf(value?.toString().orEmpty())}
    OutlinedTextField(raw,{v->if(v.length<=9&&v.all(Char::isDigit)){raw=v;change(if(v.isEmpty()&&nullable)null else v.toIntOrNull()?:0)}},
        modifier=Modifier.fillMaxWidth(),label={Text(title)},singleLine=true,enabled=enabled,isError=(raw.isEmpty()&&!nullable)||(raw.isNotEmpty()&&(raw.toIntOrNull()?:0)<=0))
}
