package com.elementeracoast.app.feature.records

import android.content.ComponentName
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.delay

@Composable internal fun RecordsSheet(onClose: () -> Unit) {
    val context=LocalContext.current
    val store=remember{RecordsStore(context)}
    var sidebar by remember{mutableStateOf(store.sidebarVisible())}
    var tracks by remember{mutableStateOf(store.tracks())}
    var controller by remember{mutableStateOf<MediaController?>(null)}
    var snapshot by remember{mutableStateOf(RecordsContract.snapshot(null,"idle",0,-1))}
    var error by remember{mutableStateOf("")}
    var lyricText by remember{mutableStateOf("")}
    var lyricId by remember{mutableStateOf<String?>(null)}
    var reviewText by remember{mutableStateOf("")}
    var query by remember{mutableStateOf("")}
    val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        try { uris.forEach{store.importReference(it)};tracks=store.tracks() } catch(e:Exception){error=e.message?:"导入失败"}
    }
    DisposableEffect(Unit){
        val future=MediaController.Builder(context,SessionToken(context,ComponentName(context,RecordsService::class.java))).buildAsync()
        var disposed=false
        future.addListener({if(!disposed)try{controller=future.get()}catch(e:Exception){error=e.message?:"播放器不可用"}},androidx.core.content.ContextCompat.getMainExecutor(context))
        onDispose{disposed=true;MediaController.releaseFuture(future)}
    }
    LaunchedEffect(controller,tracks){
        val c=controller?:return@LaunchedEffect
        while(true){
            val t=tracks.find{it.id==c.currentMediaItem?.mediaId}
            val state=when{c.playerError!=null->"error";t==null->"idle";c.playbackState==Player.STATE_ENDED->"ended";c.playbackState==Player.STATE_BUFFERING->"buffering";c.isPlaying->"playing";else->"paused"}
            snapshot=RecordsContract.snapshot(t,state,c.currentPosition,c.duration)
            delay(250)
        }
    }
    fun play(id:String){
        val c=controller?:return
        val i=tracks.indexOfFirst{it.id==id};if(i<0)return
        c.setMediaItems(tracks.map(::recordItem),i,0);c.prepare();c.play()
    }
    AlertDialog(onDismissRequest=onClose,title={Text("唱片机")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(snapshot.title?:"尚未选曲")
            Text(snapshot.lyrics?.previous?.text.orEmpty())
            Text(snapshot.lyrics?.current?.text.orEmpty(),style=MaterialTheme.typography.titleMedium)
            Text(snapshot.lyrics?.next?.text.orEmpty())
            val duration=snapshot.duration_ms?:0L
            Slider(value=(snapshot.position_ms?:0L).coerceIn(0L,duration.coerceAtLeast(0L)).toFloat(),onValueChange={controller?.seekTo(it.toLong())},valueRange=0f..duration.coerceAtLeast(1L).toFloat(),enabled=duration>0)
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                TextButton(onClick={controller?.seekToPreviousMediaItem()}){Text("上一首")}
                TextButton(onClick={val c=controller?:return@TextButton;if(c.isPlaying)c.pause() else if(c.currentMediaItem!=null)c.play() else tracks.firstOrNull()?.let{play(it.id)}}){Text(if(snapshot.state=="playing")"暂停" else "播放")}
                TextButton(onClick={controller?.seekToNextMediaItem()}){Text("下一首")}
            }
            TextButton(onClick={sidebar=!sidebar;store.setSidebarVisible(sidebar)}){Text(if(sidebar)"侧栏显示：开启" else "侧栏显示：关闭")}
            TextButton(onClick={importer.launch(arrayOf("audio/*"))}){Text("导入音频（引用原件）")}
            OutlinedTextField(value=query,onValueChange={query=it},label={Text("搜索曲名")})
            LazyColumn(Modifier.heightIn(max=160.dp)){
                items(tracks.filter{it.title.contains(query,true)},key={it.id}){t->TextButton(onClick={lyricId=t.id;lyricText=t.lyrics_text;reviewText=""}){Text(t.title)}}
            }
            if(lyricId!=null){
                TextButton(onClick={lyricId?.let(::play)}){Text("播放选中")}
                OutlinedTextField(value=lyricText,onValueChange={lyricText=it},label={Text("LRC 或普通歌词")})
                TextButton(onClick={lyricId?.let{store.saveLyrics(it,lyricText);tracks=store.tracks()}}){Text("保存歌词")}
                OutlinedTextField(value=reviewText,onValueChange={reviewText=it},label={Text("曲评")})
                TextButton(onClick={try{store.addReview(requireNotNull(lyricId),reviewText);tracks=store.tracks();reviewText=""}catch(e:Exception){error=e.message?:"保存失败"}}){Text("保存曲评")}
                LazyColumn(Modifier.heightIn(max=120.dp)){items(tracks.find{it.id==lyricId}?.reviews.orEmpty(),key={it.id}){Text(it.author+" · "+it.created_at+"\n"+it.body)}}
            }
            if(error.isNotBlank())Text(error)
            if(snapshot.state=="error")Text(controller?.playerError?.message?:"音频不可播放")
        }
    },confirmButton={TextButton(onClick=onClose){Text("关闭")}})
}
