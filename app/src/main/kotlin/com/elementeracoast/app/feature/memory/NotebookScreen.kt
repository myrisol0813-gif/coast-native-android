package com.elementeracoast.app.feature.memory

import android.content.Context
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
    Dialog(onDismissRequest=onDismiss){
        Surface(shape=MaterialTheme.shapes.extraLarge,modifier=Modifier.fillMaxWidth().heightIn(max=580.dp)){
            NotebookScreen(repository,onNotice,Modifier.fillMaxWidth().heightIn(max=560.dp),compact=true,snapshot=snapshot,onClose=onDismiss)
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
        busy=true;error=""
        scope.launch{try{block()}catch(e:CancellationException){throw e}catch(_:Exception){error="未确认操作成功，请刷新后重试。";onNotice(error)}finally{busy=false}}
    }
    fun resolve(p:RemoteNotebookPaper,action:String)=run{
        val updated=repository.resolveNotebook(p.id,action)
        rows=rows.map{if(it.id==updated.id)updated else it}.filter{it.status!="discarded"}
    }
    LaunchedEffect(repository){busy=true;try{load()}catch(e:CancellationException){throw e}catch(_:Exception){error="小本子尚不可用或读取失败。"}finally{busy=false}}
    Column(modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            if(compact){
                TextButton(onClick={tab=0}){Text("小本子",color=if(tab==0)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)}
                TextButton(onClick={tab=1}){Text("本轮勾画",color=if(tab==1)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)}
            }else Text("小本子",style=MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            if(!compact)TextButton(onClick={settingsOpen=true},enabled=cfg!=null&&!busy){Text("设置")}
            onClose?.let{TextButton(onClick=it){Text("关闭")}}
        }
        if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(tab==0){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(cfg?.let{"写入："+when(it.mode){"candidate"->"候选";"autonomous"->"自主";else->"关闭"}+" · 携带："+(if(it.inject)"开启"else "关闭")}.orEmpty(),style=MaterialTheme.typography.labelSmall)
                Spacer(Modifier.weight(1f));TextButton(onClick={run{load()}},enabled=!busy){Text("刷新")}
            }
            LazyColumn(state=list,modifier=Modifier.weight(1f).testTag("notebook_list"),verticalArrangement=Arrangement.spacedBy(8.dp)){
                if(loaded&&rows.isEmpty())item{Text("小本子还是空的。")}
                items(rows,key={it.id}){p->NotebookPaper(p){Row{TextButton(onClick={resolve(p,"confirm")},enabled=!busy){Text("同意写入")};TextButton(onClick={discard=p},enabled=!busy){Text("丢弃")}}}}
                if(cursor!=null)item{TextButton(onClick={val next=cursor;run{load(next)}},enabled=!busy){Text("更早的纸条")}}
            }
        }else LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){
            item{Text(snapshot?.let{reason(it)+" · "+it.estimatedTokens+" / "+it.budgetTokens+" tokens"}?:"该回复没有独立摘录回执。")}
            items(snapshot?.items.orEmpty(),key={it.id}){p->NotebookPaper(p)}
        }
    }
    discard?.let{p->AlertDialog(onDismissRequest={discard=null},title={Text("丢弃候选？")},text={Text("保留审计顺序，不再参与召回。")},confirmButton={TextButton(onClick={discard=null;resolve(p,"discard")}){Text("丢弃")}},dismissButton={TextButton(onClick={discard=null}){Text("取消")}})}
    if(settingsOpen&&cfg!=null)NotebookSettingsDialog(cfg!!,ctx,{settingsOpen=false}){patch->run{cfg=repository.patchNotebook(patch);settingsOpen=false}}
}

@Composable
private fun NotebookPaper(p:RemoteNotebookPaper,actions:(@Composable ()->Unit)?=null){
    Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.33f),modifier=Modifier.fillMaxWidth().testTag("notebook_paper_"+p.seq)){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
            Text("第 "+p.volume+" 卷 · #"+p.seq+" · "+timeOf(p.createdAt),style=MaterialTheme.typography.labelSmall)
            Text(p.model+" · "+p.windowTitle,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(p.body)
            Text(if(p.status=="pending")"待确认" else "已确认",style=MaterialTheme.typography.labelSmall)
            if(p.status=="pending")actions?.invoke()
        }
    }
}
@Composable
private fun NotebookSettingsDialog(cfg:RemoteNotebookSettings,ctx:Context,onClose:()->Unit,onSave:(JsonObject)->Unit){
    var mode by remember(cfg.revision){mutableStateOf(cfg.mode)}
    var inject by remember(cfg.revision){mutableStateOf(cfg.inject)}
    var random by remember(cfg.revision){mutableStateOf(cfg.randomEnabled)}
    var n by remember(cfg.revision){mutableStateOf(cfg.fixedN.toString())}
    var guide by remember(cfg.revision){mutableStateOf(cfg.guide)}
    var shortcut by remember{mutableStateOf(NotebookShortcut.enabled(ctx))}
    var confirm by remember{mutableStateOf(false)}
    val valid=n.toIntOrNull()?.let{it in 0..10}==true&&guide.encodeToByteArray().size<=4000
    fun save(){onSave(buildJsonObject{put("expected_revision",cfg.revision);put("mode",mode);put("confirm_write",mode!=cfg.mode&&mode!="off");put("inject",inject);put("fixed_n",n.toInt());put("random_enabled",random);put("guide",guide)})}
    AlertDialog(onDismissRequest=onClose,title={Text("小本子设置")},text={
        Column(Modifier.heightIn(max=440.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
            listOf("off" to "关闭","candidate" to "候选确认","autonomous" to "自主写入").forEach{(v,label)->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=mode==v,onClick={mode=v});Text(label)}}
            Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=inject,onCheckedChange={inject=it});Text("自动携带总开关")}
            OutlinedTextField(value=n,onValueChange={n=it.take(2)},label={Text("固定最近 N 张（0–10）")},singleLine=true)
            Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=random,onCheckedChange={random=it});Text("概率抽取")}
            Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=shortcut,onCheckedChange={shortcut=it;NotebookShortcut.set(ctx,it)});Text("本机聊天小本子快捷入口")}
            OutlinedTextField(value=guide,onValueChange={guide=it},label={Text("书写目光")},minLines=3,maxLines=6)
            Text("每张 4000 UTF-8 字节 / 每轮 3 张；携带最多 10 张、1200 估算 tokens；每卷 100 张。",style=MaterialTheme.typography.labelSmall)
        }
    },confirmButton={TextButton(enabled=valid,onClick={if(mode!=cfg.mode&&mode!="off")confirm=true else save()}){Text("保存")}},dismissButton={TextButton(onClick=onClose){Text("取消")}})
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("明确授权写入？")},text={Text(if(mode=="autonomous")"模型可直接保存正式纸条。"else "模型可提交纸条，由屋主确认。")},confirmButton={TextButton(onClick={confirm=false;save()}){Text("授权并保存")}},dismissButton={TextButton(onClick={confirm=false}){Text("取消")}})
}
