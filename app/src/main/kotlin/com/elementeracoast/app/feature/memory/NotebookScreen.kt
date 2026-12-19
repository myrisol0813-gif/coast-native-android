@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.elementeracoast.app.feature.memory

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.elementeracoast.app.core.remote.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal object NotebookShortcut {
    private fun prefs(c:Context)=c.getSharedPreferences("coast-notebook-ui",Context.MODE_PRIVATE)
    fun enabled(c:Context)=prefs(c).getBoolean("local_shortcut",true)
    fun set(c:Context,value:Boolean){prefs(c).edit().putBoolean("local_shortcut",value).apply()}
}
private fun timeOf(ms:Long)=Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
private fun reason(n:RemoteDeskNotebook)=when(n.reason){"selected"->"本轮已组包";"injection_off"->"自动携带关闭";"both_off"->"固定与随机均关闭";"budget"->"预算不足";else->"本轮未选中"}

@Composable
internal fun NotebookPopup(repository:MemoryRepository,snapshot:RemoteDeskNotebook?,onNotice:(String)->Unit,onDismiss:()->Unit){
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(shape=MaterialTheme.shapes.extraLarge,modifier=Modifier.widthIn(max=620.dp).fillMaxWidth(.96f).fillMaxHeight(.90f).imePadding()){
            NotebookScreen(repository,onNotice,Modifier.fillMaxSize(),compact=true,snapshot=snapshot,onClose=onDismiss)
        }
    }
}

@Composable
internal fun NotebookScreen(repository:MemoryRepository,onNotice:(String)->Unit,modifier:Modifier=Modifier,compact:Boolean=false,snapshot:RemoteDeskNotebook?=null,onClose:(()->Unit)?=null){
    val scope=rememberCoroutineScope()
    val ctx=LocalContext.current
    var cfg by remember(repository){mutableStateOf<RemoteNotebookSettings?>(null)}
    var rows by remember(repository){mutableStateOf<List<RemoteNotebookPaper>>(emptyList())}
    var cursor by remember(repository){mutableStateOf<Int?>(null)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    var loaded by remember{mutableStateOf(false)}
    var resolution by remember{mutableStateOf<String?>(null)}
    var settingsOpen by remember{mutableStateOf(false)}
    var tab by remember{mutableStateOf(0)}
    var discard by remember{mutableStateOf<RemoteNotebookPaper?>(null)}
    val list=rememberLazyListState()
    suspend fun load(before:Int?=null){
        val page=repository.notebook(before,if(compact)5 else 20)
        cfg=page.settings
        rows=if(before==null)page.items else (rows+page.items).distinctBy{it.id}
        cursor=page.nextCursor;loaded=true
    }
    fun run(block:suspend ()->Unit){
        if(busy)return
        busy=true;error="";resolution=null
        scope.launch{try{block()}catch(e:CancellationException){throw e}catch(e:Exception){error=when(e){is com.elementeracoast.app.core.network.CoastApiException->"小本子请求未确认（HTTP "+e.status+"）。请刷新核对。";else->"未确认操作成功，请刷新后重试。"};onNotice(error)}finally{busy=false}}
    }
    fun resolve(p:RemoteNotebookPaper,action:String)=run{
        val updated=repository.resolveNotebook(p.id,action)
        val expected=if(action=="confirm")"confirmed" else "discarded"
        check(updated==p.copy(status=expected,resolvedAt=updated.resolvedAt)&&updated.resolvedAt!=null){"摘录回执身份不符。"}
        val readback=repository.notebook(p.seq+1,1).items.firstOrNull()
        check(if(expected=="confirmed")readback==updated else readback?.id!=p.id){"摘录读回尚未确认。"}
        rows=rows.map{if(it.id==updated.id)updated else it}.filter{it.status!="discarded"}
        resolution=if(expected=="confirmed")"已确认 #"+p.seq else "已丢弃 #"+p.seq
    }
    LaunchedEffect(repository){busy=true;try{load()}catch(e:CancellationException){throw e}catch(_:Exception){error="小本子尚不可用或读取失败。"}finally{busy=false}}
    var filter by remember(repository){mutableStateOf("all")}
    var query by remember(repository){mutableStateOf("")}
    var searching by remember(repository){mutableStateOf(false)}
    val filtered=remember(rows,query,filter){notebookMatches(rows,query,filter)}
    val remaining=remember(rows){rows.count{it.status=="pending"}}
    val snapshotList=rememberLazyListState()
    LaunchedEffect(query,filter){list.scrollToItem(0)}
    Column(modifier.semantics{testTagsAsResourceId=true}.padding(horizontal=12.dp,vertical=4.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            if(compact){
                listOf("小本子","本轮勾画").forEachIndexed{i,label->
                    TextButton(onClick={tab=i},modifier=Modifier.testTag(if(i==0)"notebook_tab_papers" else "notebook_tab_snapshot")){
                        Text(label,color=if(tab==i)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }else{
                Column(Modifier.weight(1f)){
                    Text("小本子",style=MaterialTheme.typography.titleMedium)
                    cfg?.let{
                        Text(when(it.mode){"candidate"->"候选确认";"autonomous"->"自主写入";else->"写入关闭"}+
                            (if(it.inject)" · 携带开启" else " · 携带关闭"),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick={run{load();list.scrollToItem(0)}},enabled=!busy){Icon(Icons.Rounded.Refresh,"刷新")}
                TextButton(onClick={settingsOpen=true},enabled=cfg!=null&&!busy){Text("设置")}
            }
            if(compact){
                Spacer(Modifier.weight(1f))
                onClose?.let{TextButton(onClick=it){Text("关闭")}}
            }
        }
        if(error.isNotEmpty())Row(verticalAlignment=Alignment.CenterVertically){
            Text(error,Modifier.weight(1f),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
            TextButton(onClick={run{load()}},enabled=!busy){Text("重试")}
        }
        if(tab==0){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    listOf("all" to "全部","pending" to "待确认 $remaining","confirmed" to "已确认").forEach{(id,label)->
                        FilterChip(selected=filter==id,onClick={filter=id},label={Text(label)},modifier=Modifier.testTag("notebook_filter_"+id))
                    }
                }
                IconButton(onClick={searching=!searching;query=""}){Icon(if(searching)Icons.Rounded.Close else Icons.Rounded.Search,if(searching)"收起搜索" else "搜索纸条")}
            }
            if(searching)OutlinedTextField(value=query,onValueChange={query=it},modifier=Modifier.fillMaxWidth().testTag("notebook_search"),
                placeholder={Text("正文、窗口、模型或序号")},singleLine=true,shape=MaterialTheme.shapes.large)
            Box(Modifier.fillMaxWidth().height(22.dp),contentAlignment=Alignment.CenterStart){
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                else if(resolution!=null)Text(resolution.orEmpty(),style=MaterialTheme.typography.labelSmall,modifier=Modifier.testTag("notebook_resolution"))
                else if(loaded)Text("已读 "+rows.size+" 张 · 显示 "+filtered.size+" 张"+if(cursor!=null)" · 仅筛选已加载的纸条" else " · 已到最早",
                    style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyColumn(state=list,modifier=Modifier.weight(1f).testTag("notebook_list"),verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(bottom=12.dp)){
                if(loaded&&filtered.isEmpty())item{Text(when{
                    rows.isEmpty()->"小本子还是空的。"
                    cursor!=null->"已加载的纸条里没有匹配项，可以继续往前翻。"
                    filter=="pending"&&query.isBlank()->"没有待确认的纸条。"
                    else->"没有匹配的纸条。"
                },style=MaterialTheme.typography.bodyMedium)}
                items(filtered,key={it.id}){p->NotebookPaper(p){
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
                        FilledTonalButton(onClick={resolve(p,"confirm")},enabled=!busy,modifier=Modifier.testTag("notebook_confirm_"+p.seq)){Text("同意写入")}
                        TextButton(onClick={discard=p},enabled=!busy,modifier=Modifier.testTag("notebook_discard_"+p.seq)){Text("丢弃")}
                    }
                }}
                if(cursor!=null)item{OutlinedButton(onClick={val next=cursor;run{load(next)}},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("更早的纸条")}}
            }
        }else LazyColumn(state=snapshotList,modifier=Modifier.weight(1f).testTag("notebook_snapshot_list"),verticalArrangement=Arrangement.spacedBy(8.dp)){
            item{
                Text(snapshot?.let{(if(it.delivered)"本轮已组包" else reason(it))+" · "+it.estimatedTokens+" / "+it.budgetTokens+" tokens"}?:"该回复没有独立摘录回执。")
                if(snapshot!=null&&snapshot.omittedBudget>0)Text("预算未容纳 "+snapshot.omittedBudget+" 张",style=MaterialTheme.typography.bodySmall)
            }
            items(snapshot?.items.orEmpty(),key={it.id}){p->NotebookPaper(p)}
            if(snapshot?.writes?.isNotEmpty()==true){
                item{Text("本轮写下 · 保存时的状态",style=MaterialTheme.typography.titleSmall)}
                items(snapshot.writes,key={"write:"+it.id}){p->NotebookPaper(p)}
            }
        }
    }
    discard?.let{p->AlertDialog(onDismissRequest={discard=null},title={Text("丢弃候选？")},text={Text("保留审计顺序，不再参与召回。")},confirmButton={TextButton(onClick={discard=null;resolve(p,"discard")},modifier=Modifier.semantics{testTagsAsResourceId=true}.testTag("notebook_discard_commit")){Text("丢弃")}},dismissButton={TextButton(onClick={discard=null},modifier=Modifier.semantics{testTagsAsResourceId=true}.testTag("notebook_discard_cancel")){Text("取消")}})}
    if(settingsOpen&&cfg!=null)NotebookSettingsDialog(cfg!!,ctx,{settingsOpen=false}){patch,shortcut->run{cfg=repository.patchNotebook(patch);NotebookShortcut.set(ctx,shortcut);settingsOpen=false}}
}

internal fun notebookMatches(papers:List<RemoteNotebookPaper>,input:String,status:String):List<RemoteNotebookPaper>{
    val q=input.trim()
    return papers.filter{p->
        (status=="all"||p.status==status)&&(q.isEmpty()||p.body.contains(q,true)||p.model.contains(q,true)||
            p.windowTitle.contains(q,true)||p.seq.toString()==q.removePrefix("#"))
    }
}
@Composable
private fun NotebookPaper(p:RemoteNotebookPaper,actions:(@Composable ()->Unit)?=null){
    val colors=MaterialTheme.colorScheme
    var expanded by rememberSaveable(p.id,p.version){mutableStateOf(false)}
    val long=p.body.length>165||p.body.count{it=='\n'}>=5
    Surface(shape=MaterialTheme.shapes.large,color=if(p.status=="pending")colors.secondaryContainer.copy(alpha=.55f) else colors.surfaceContainer,
        modifier=Modifier.fillMaxWidth().testTag("notebook_paper_"+p.seq)){
        Column(Modifier.padding(horizontal=14.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("第 "+p.volume+" 卷 · #"+p.seq+" · "+timeOf(p.createdAt),Modifier.weight(1f),style=MaterialTheme.typography.labelSmall)
                Text(if(p.status=="pending")"待确认" else "已确认",color=colors.primary,style=MaterialTheme.typography.labelMedium)
            }
            SelectionContainer{
                Text(if(!expanded&&long)p.body.take(165).dropLastWhile{it.isHighSurrogate()}.lineSequence().take(5).joinToString("\n").trimEnd()+"…" else p.body,style=MaterialTheme.typography.bodyLarge)
            }
            if(long)TextButton(onClick={expanded=!expanded}){Text(if(expanded)"收起正文" else "展开全文")}
            Text(p.model+" · "+p.windowTitle,style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
            if(p.status=="pending")actions?.invoke()
        }
    }
}
@Composable
private fun NotebookSettingsDialog(cfg:RemoteNotebookSettings,ctx:Context,onClose:()->Unit,onSave:(JsonObject,Boolean)->Unit){
    var mode by remember(cfg.revision){mutableStateOf(cfg.mode)}
    var inject by remember(cfg.revision){mutableStateOf(cfg.inject)}
    var random by remember(cfg.revision){mutableStateOf(cfg.randomEnabled)}
    var n by remember(cfg.revision){mutableStateOf(cfg.fixedN.toString())}
    var guide by remember(cfg.revision){mutableStateOf(cfg.guide)}
    var shortcut by remember{mutableStateOf(NotebookShortcut.enabled(ctx))}
    var confirm by remember{mutableStateOf(false)}
    val valid=n.toIntOrNull()?.let{it in 0..10}==true&&guide.encodeToByteArray().size<=4000
    fun save(){onSave(buildJsonObject{put("expected_revision",cfg.revision);put("mode",mode);put("confirm_write",mode!=cfg.mode&&mode!="off");put("inject",inject);put("fixed_n",n.toInt());put("random_enabled",random);put("guide",guide)},shortcut)}
    AlertDialog(onDismissRequest=onClose,title={Text("小本子设置")},text={
        Column(Modifier.semantics{testTagsAsResourceId=true}.testTag("notebook_settings_scroll").heightIn(max=440.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
            listOf("off" to "关闭","candidate" to "候选确认","autonomous" to "自主写入").forEach{(v,label)->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=mode==v,onClick={mode=v});Text(label)}}
            Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=inject,onCheckedChange={inject=it},modifier=Modifier.testTag("notebook_inject_switch"));Text("自动携带总开关")}
            OutlinedTextField(value=n,onValueChange={n=it.filter(Char::isDigit).take(2)},label={Text("固定最近 N 张（0–10）")},singleLine=true)
            Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=random,onCheckedChange={random=it},modifier=Modifier.testTag("notebook_random_switch"));Text("概率抽取")}
            Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=shortcut,onCheckedChange={shortcut=it},modifier=Modifier.testTag("notebook_shortcut_switch"));Text("本机聊天小本子快捷入口")}
            OutlinedTextField(value=guide,onValueChange={guide=it},label={Text("书写目光")},minLines=3,maxLines=6,isError=guide.encodeToByteArray().size>4000,supportingText={Text(guide.encodeToByteArray().size.toString()+" / 4000 UTF-8 字节")})
            Text("每张 4000 UTF-8 字节 / 每轮 3 张；携带最多 10 张、1200 估算 tokens；每卷 100 张。",style=MaterialTheme.typography.labelSmall)
        }
    },confirmButton={TextButton(enabled=valid,onClick={if(mode!=cfg.mode&&mode!="off")confirm=true else save()}){Text("保存")}},dismissButton={TextButton(onClick=onClose){Text("取消")}})
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("明确授权写入？")},text={Text(if(mode=="autonomous")"模型可直接保存正式纸条。"else "模型可提交纸条，由屋主确认。")},confirmButton={TextButton(onClick={confirm=false;save()}){Text("授权并保存")}},dismissButton={TextButton(onClick={confirm=false}){Text("取消")}})
}
