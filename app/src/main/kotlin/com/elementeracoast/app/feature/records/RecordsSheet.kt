package com.elementeracoast.app.feature.records

import android.content.ComponentName
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

@Composable internal fun RecordsSheet(onOpenDeck:()->Unit,onClose: () -> Unit) {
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
    var playlists by remember{mutableStateOf(store.playlists())}
    var playlistId by remember{mutableStateOf<String?>(null)}
    var playlistName by remember{mutableStateOf("")}
    var confirmDelete by remember{mutableStateOf(false)}
    fun editPlaylist(block:()->Unit){try{block();playlists=store.playlists();error=""}catch(e:Exception){error=e.message?:"歌单保存失败"}}
    val files=remember{RecordFiles(context.applicationContext,store)}
    val scope=rememberCoroutineScope()
    var reference by remember{mutableStateOf(false)}
    var locateReference by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var queue by remember{mutableStateOf(emptyList<String>())}
    var shuffle by remember{mutableStateOf(false)}
    var repeatMode by remember{mutableIntStateOf(Player.REPEAT_MODE_OFF)}
    var volume by remember{mutableFloatStateOf(1f)}
    var line by remember{mutableStateOf("1")}
    var removeId by remember{mutableStateOf<String?>(null)}
    var deleteTrackId by remember{mutableStateOf<String?>(null)}
    val textFile=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val id=lyricId
        if(id!=null&&uri!=null){
            busy=true
            scope.launch{
                try{
                    val text=withContext(Dispatchers.IO){files.readText(uri)}
                    if(lyricId==id){lyricText=text;line="1";error=""}
                }catch(e:Exception){error="无法读取，请选择 4 MB 以内的 UTF-8 或带字节序标记的 UTF-16 文本"}
                finally{busy=false}
            }
        }
    }
    fun importing(work:()->Unit){
        busy=true
        scope.launch{
            try{error="";withContext(Dispatchers.IO){work()}}
            catch(e:Exception){error=e.message?:"导入失败，请检查文件或重新定位"}
            finally{tracks=store.tracks();busy=false}
        }
    }
    val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        val link=reference
        importing{uris.forEach{files.importAudio(it,link)}}
    }
    val cover=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val id=lyricId
        if(id!=null&&uri!=null)importing{files.setCover(id,uri)}
    }
    val locate=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val old=tracks.find{it.id==lyricId}
        if(old!=null&&uri!=null){
            busy=true
            scope.launch{
                try{
                    val next=withContext(Dispatchers.IO){files.importAudio(uri,locateReference,old.id)}
                    controller?.let{c->
                        val index=(0 until c.mediaItemCount).firstOrNull{c.getMediaItemAt(it).mediaId==next.id}
                        if(index!=null){
                            val selected=c.currentMediaItemIndex==index
                            val position=if(selected)c.currentPosition.coerceIn(0L,next.duration_ms?:Long.MAX_VALUE) else 0L
                            if(selected)c.pause()
                            c.replaceMediaItem(index,recordItem(next))
                            if(selected){c.seekTo(index,position);c.prepare()}
                        }
                    }
                    error=""
                }catch(e:Exception){error=e.message?:"无法重新定位"}
                finally{tracks=store.tracks();busy=false}
            }
        }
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
            queue=(0 until c.mediaItemCount).map{c.getMediaItemAt(it).mediaId}
            shuffle=c.shuffleModeEnabled;repeatMode=c.repeatMode;volume=c.volume
            delay(250)
        }
    }
    fun play(id:String,queue:List<RecordTrack> = tracks){
        val c=controller?:run{error="播放器未连接";return}
        val playable=queue.filter{it.uri.isNotBlank()}
        val i=playable.indexOfFirst{it.id==id};if(i<0){error="音频原件缺失，请重新定位";return}
        c.setMediaItems(playable.map(::recordItem),i,0);c.prepare();c.play()
    }
    AlertDialog(onDismissRequest=onClose,title={Text("唱片机")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            TextButton(onClick=onOpenDeck){Text("打开光碟机")}
            Text(snapshot.title?:"尚未选曲")
            Text("队列 "+(queue.indexOf(snapshot.track_id.orEmpty())+1)+" / "+queue.size+" · "+(snapshot.position_ms?:0)/1000+" 秒")
            LazyColumn(Modifier.heightIn(max=100.dp)){
                items(queue){id->TextButton(onClick={controller?.seekToDefaultPosition(queue.indexOf(id))}){
                    Text((if(id==snapshot.track_id)"▶ " else "")+(tracks.find{it.id==id}?.title?:"不可用"))
                }}
            }
            Row{
                TextButton(onClick={controller?.shuffleModeEnabled=!shuffle}){Text(if(shuffle)"随机 · 开" else "随机 · 关")}
                TextButton(onClick={controller?.repeatMode=when(repeatMode){
                    Player.REPEAT_MODE_OFF->Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL->Player.REPEAT_MODE_ONE
                    else->Player.REPEAT_MODE_OFF
                }}){Text(when(repeatMode){Player.REPEAT_MODE_ALL->"列表循环";Player.REPEAT_MODE_ONE->"单曲循环";else->"顺序播放"})}
            }
            Text("音量")
            Slider(value=volume,onValueChange={controller?.volume=it;volume=it})
            Text(snapshot.lyrics?.previous?.text.orEmpty())
            Text(snapshot.lyrics?.current?.text.orEmpty(),style=MaterialTheme.typography.titleMedium)
            Text(snapshot.lyrics?.next?.text.orEmpty())
            val duration=snapshot.duration_ms?:0L
            Slider(value=(snapshot.position_ms?:0L).coerceIn(0L,duration.coerceAtLeast(0L)).toFloat(),onValueChange={controller?.seekTo(it.toLong())},valueRange=0f..duration.coerceAtLeast(1L).toFloat(),enabled=duration>0)
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                TextButton(onClick={controller?.seekToPreviousMediaItem()}){Text("上一首")}
                TextButton(onClick={val c=controller?:return@TextButton;if(c.playWhenReady&&c.playbackState!=Player.STATE_ENDED)c.pause() else if(c.currentMediaItem!=null){if(c.playbackState==Player.STATE_ENDED)c.seekTo(0);if(c.playbackState==Player.STATE_IDLE)c.prepare();c.play()} else tracks.firstOrNull()?.let{play(it.id)}}){Text(if(snapshot.state=="playing")"暂停" else "播放")}
                TextButton(onClick={controller?.seekToNextMediaItem()}){Text("下一首")}
            }
            TextButton(onClick={sidebar=!sidebar;store.setSidebarVisible(sidebar)}){Text(if(sidebar)"侧栏显示：开启" else "侧栏显示：关闭")}
            if(busy)LinearProgressIndicator()
            TextButton(enabled=!busy,onClick={reference=false;importer.launch(arrayOf("audio/*"))}){Text("导入音频副本")}
            TextButton(enabled=!busy,onClick={reference=true;importer.launch(arrayOf("audio/*"))}){Text("导入音频（引用原件）")}
            OutlinedTextField(value=query,onValueChange={query=it},label={Text("搜索曲名、艺人或曲评")})
            LazyColumn(Modifier.heightIn(max=160.dp)){
                items(tracks.filter{it.title.contains(query,true)||it.artist.contains(query,true)||it.reviews.any{v->v.body.contains(query,true)}},key={it.id}){t->TextButton(onClick={lyricId=t.id;lyricText=RecordsContract.editable(t);line="1";reviewText=""}){Text(t.title)}}
            }
            Text("私人歌单",style=MaterialTheme.typography.titleMedium)
            Text("播放歌单会替换队列；编辑不会中断当前播放。")
            TextButton(onClick={editPlaylist{val p=store.savePlaylist(null,"新歌单",emptyList());playlistId=p.id;playlistName=p.name}}){Text("新建歌单")}
            LazyColumn(Modifier.heightIn(max=120.dp)){items(playlists,key={it.id}){p->TextButton(onClick={playlistId=p.id;playlistName=p.name}){Text(p.name+" · "+p.track_ids.size+" 首")}}}
            playlists.find{it.id==playlistId}?.let{p->
                OutlinedTextField(value=playlistName,onValueChange={playlistName=it},label={Text("歌单名称")})
                Row{TextButton(onClick={editPlaylist{store.savePlaylist(p.id,playlistName,p.track_ids)}}){Text("保存名称")};TextButton(onClick={val q=p.track_ids.mapNotNull{id->tracks.find{it.id==id}};if(q.isEmpty())error="歌单没有可播放曲目" else play(q.first().id,q)}){Text("播放歌单")}}
                TextButton(onClick={editPlaylist{val id=requireNotNull(lyricId){"请先选择曲目"};store.savePlaylist(p.id,p.name,p.track_ids+id)}}){Text("加入当前选中曲目")}
                TextButton(onClick={confirmDelete=true}){Text("删除歌单")}
                p.track_ids.forEachIndexed{i,id->
                    Text(tracks.find{it.id==id}?.title?:"曲目缺失")
                    Row{
                        TextButton(enabled=i>0,onClick={editPlaylist{val q=p.track_ids.toMutableList();java.util.Collections.swap(q,i,i-1);store.savePlaylist(p.id,p.name,q)}}){Text("上移")}
                        TextButton(enabled=i<p.track_ids.lastIndex,onClick={editPlaylist{val q=p.track_ids.toMutableList();java.util.Collections.swap(q,i,i+1);store.savePlaylist(p.id,p.name,q)}}){Text("下移")}
                        TextButton(onClick={removeId=id}){Text("移除")}
                    }
                }
            }
            if(lyricId!=null){
                TextButton(onClick={lyricId?.let(::play)}){Text("播放选中")}
                tracks.find{it.id==lyricId}?.let{t->
                    var title by remember(t.id){mutableStateOf(t.title)}
                    var artist by remember(t.id){mutableStateOf(t.artist)}
                    OutlinedTextField(value=title,onValueChange={title=it.take(200)},label={Text("曲名")})
                    OutlinedTextField(value=artist,onValueChange={artist=it.take(200)},label={Text("艺人")})
                    TextButton(enabled=!busy&&title.isNotBlank(),onClick={store.update(t.id){it.copy(title=title.trim(),artist=artist.trim())};tracks=store.tracks()}){Text("保存信息")}
                    TextButton(enabled=!busy,onClick={cover.launch(arrayOf("image/jpeg","image/png","image/webp"))}){Text(if(t.cover==null)"导入封面" else "更换封面")}
                    if(!t.uri.startsWith("asset:")){
                        Text(if(t.uri.isBlank())"原件缺失，请重新定位" else if(t.uri.startsWith("content:"))"引用原件" else "本机副本")
                        TextButton(enabled=!busy,onClick={locateReference=false;locate.launch(arrayOf("audio/*"))}){Text("重新定位 · 保存副本")}
                        TextButton(enabled=!busy,onClick={locateReference=true;locate.launch(arrayOf("audio/*"))}){Text("重新定位 · 引用原件")}
                        TextButton(enabled=!busy,onClick={deleteTrackId=t.id}){Text("删除曲目")}
                    }
                }
                TextButton(enabled=!busy,onClick={textFile.launch(arrayOf("*/*"))}){Text("导入 LRC 或 TXT 到编辑框")}
                OutlinedTextField(value=lyricText,onValueChange={lyricText=it},label={Text("LRC 或普通歌词")})
                OutlinedTextField(value=line,onValueChange={line=it.filter(Char::isDigit).take(6)},label={Text("校准行号，从 1 开始")})
                TextButton(enabled=snapshot.track_id==lyricId&&duration>0,onClick={
                    try{
                        val index=(line.toIntOrNull()?:0)-1
                        lyricText=RecordsContract.stampLine(lyricText,index,requireNotNull(controller).currentPosition)
                        line=(index+2).toString();error=""
                    }catch(e:Exception){error=e.message?:"校准失败"}
                }){Text("本行对齐当前时间")}
                TextButton(enabled=!busy,onClick={
                    try{store.saveLyrics(requireNotNull(lyricId),lyricText);tracks=store.tracks();error=""}
                    catch(e:Exception){error=e.message?:"歌词保存失败"}
                }){Text("保存歌词")}
                OutlinedTextField(value=reviewText,onValueChange={reviewText=it},label={Text("曲评")})
                TextButton(onClick={try{store.addReview(requireNotNull(lyricId),reviewText);tracks=store.tracks();reviewText=""}catch(e:Exception){error=e.message?:"保存失败"}}){Text("保存曲评")}
                LazyColumn(Modifier.heightIn(max=120.dp)){items(tracks.find{it.id==lyricId}?.reviews.orEmpty(),key={it.id}){Text((it.model_version?:it.author)+" · "+it.created_at+"\n"+it.body)}}
            }
            if(error.isNotBlank())Text(error)
            if(snapshot.state=="error")Text(controller?.playerError?.message?:"音频不可播放")
        }
    },confirmButton={TextButton(onClick=onClose){Text("关闭")}})
    deleteTrackId?.let{id->
        AlertDialog(onDismissRequest={deleteTrackId=null},title={Text("删除这首本地曲目？")},
            text={Text("将移除本机副本或引用、封面、歌词、曲评和歌单中的关联。外部原文件会保留。")},
            confirmButton={TextButton(onClick={
                deleteTrackId=null
                try{
                    val cleared=files.deleteTrack(id)
                    LivePlayback.player?.let{player->
                        if(player.currentMediaItem?.mediaId==id)player.pause()
                        for(i in player.mediaItemCount-1 downTo 0){
                            if(player.getMediaItemAt(i).mediaId==id)player.removeMediaItem(i)
                        }
                    }
                    if(lyricId==id){lyricId=null;lyricText="";reviewText=""}
                    error=if(cleared)"" else "曲目已移除，部分本地文件未能清理"
                }catch(e:Exception){error=e.message?:"删除失败"}
                finally{tracks=store.tracks();playlists=store.playlists()}
            }){Text("删除")}},dismissButton={TextButton(onClick={deleteTrackId=null}){Text("取消")}})
    }
    removeId?.let{id->
        AlertDialog(onDismissRequest={removeId=null},title={Text("从歌单移除这首歌？")},text={Text("保留曲库原件与当前队列。")},
            confirmButton={TextButton(onClick={
                playlists.find{it.id==playlistId}?.let{p->editPlaylist{store.savePlaylist(p.id,p.name,p.track_ids.filterNot{it==id})}}
                removeId=null
            }){Text("移除")}},dismissButton={TextButton(onClick={removeId=null}){Text("取消")}})
    }
    if(confirmDelete)AlertDialog(onDismissRequest={confirmDelete=false},title={Text("删除歌单？")},text={Text("曲目和曲评将保留。")},confirmButton={TextButton(onClick={editPlaylist{store.deletePlaylist(requireNotNull(playlistId));playlistId=null};confirmDelete=false}){Text("删除")}},dismissButton={TextButton(onClick={confirmDelete=false}){Text("取消")}})
}
