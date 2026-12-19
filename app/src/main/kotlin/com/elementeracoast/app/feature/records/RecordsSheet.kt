package com.elementeracoast.app.feature.records

import android.content.ComponentName
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
        error=""
        c.setMediaItems(playable.map(::recordItem),i,0);c.prepare();c.play()
    }
    var showImport by remember{mutableStateOf(false)}
    var newName by remember{mutableStateOf<String?>(null)}
    var page by remember{mutableStateOf("library")}
    var more by remember{mutableStateOf<String?>(null)}
    var picking by remember{mutableStateOf(false)}
    var renaming by remember{mutableStateOf(false)}
    var adding by remember{mutableStateOf(false)}
    var addQuery by remember{mutableStateOf("")}
    val catalog=remember(tracks){tracks.associateBy{it.id}}
    val visible=remember(tracks,query){recordSearch(tracks,query)}
    val playlist=playlists.find{it.id==playlistId}
    val currentId=snapshot.track_id
    val c=controller
    val playing=c?.playWhenReady==true&&snapshot.state !in setOf("ended","error")
    val colors=MaterialTheme.colorScheme
    val libraryScroll=rememberLazyListState()
    val playlistsScroll=rememberLazyListState()
    val queueScroll=rememberLazyListState()
    val detailsScroll=rememberLazyListState()
    fun back(){
        when{
            adding->adding=false
            page=="lists"&&playlistId!=null->{playlistId=null;renaming=false}
            page!="library"->page="library"
            else->onClose()
        }
    }
    fun select(t:RecordTrack){
        if(lyricId!=t.id){
            lyricId=t.id;lyricText=RecordsContract.editable(t);line="1";reviewText=""
        }
        error="";more=t.id;picking=false
    }
    fun playQueue(id:String){
        val player=controller?:return
        val index=(0 until player.mediaItemCount).indexOfFirst{player.getMediaItemAt(it).mediaId==id}
        if(index<0)return
        player.seekToDefaultPosition(index)
        if(player.playbackState==Player.STATE_IDLE)player.prepare()
        player.play()
    }
    fun toggle(){
        val player=controller?:return
        if(player.playWhenReady&&player.playbackState!=Player.STATE_ENDED&&player.playerError==null)player.pause()
        else if(player.currentMediaItem!=null){
            if(player.playbackState==Player.STATE_ENDED)player.seekTo(0)
            if(player.playbackState==Player.STATE_IDLE)player.prepare()
            player.play()
        }else tracks.firstOrNull{it.uri.isNotBlank()}?.let{play(it.id)}
    }
    fun nextUp(t:RecordTrack,keepOpen:Boolean){
        val player=controller?:return
        val ids=(0 until player.mediaItemCount).map{player.getMediaItemAt(it).mediaId}
        val next=recordNextIndex(ids,player.currentMediaItem?.mediaId,t.id)?:return
        if(player.shuffleModeEnabled||t.uri.isBlank())return
        val existing=ids.indexOf(t.id)
        if(existing<0)player.addMediaItem(next,recordItem(t)) else player.moveMediaItem(existing,next)
        if(!keepOpen)more=null
        page="queue"
    }
    val duration=snapshot.duration_ms?:0L
    LaunchedEffect(query){if(page=="library")libraryScroll.scrollToItem(0)}
    LaunchedEffect(page,playlistId,adding,addQuery){if(page=="lists"&&playlistId!=null)detailsScroll.scrollToItem(0)}
    LaunchedEffect(page){if(page=="queue")queueScroll.scrollToItem(0)}
    Dialog(onDismissRequest={back()},properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(modifier=Modifier.widthIn(max=660.dp).fillMaxWidth().fillMaxHeight(.96f).padding(horizontal=6.dp).imePadding(),
            shape=MaterialTheme.shapes.extraLarge){
            Column(Modifier.fillMaxSize().padding(horizontal=12.dp,vertical=6.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    if(page!="library")RecordIcon(Icons.AutoMirrored.Rounded.ArrowBack,"返回"){back()}
                    Text("唱片机",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
                    TextButton(onClick=onOpenDeck){Text("打开光碟机")}
                    RecordIcon(Icons.Rounded.Close,"关闭",onClick=onClose)
                }
                val tabs=listOf("library" to "曲库","lists" to "歌单","queue" to "队列","settings" to "设置")
                TabRow(selectedTabIndex=tabs.indexOfFirst{it.first==page}){
                    tabs.forEach{(id,label)->Tab(selected=page==id,onClick={
                        if(id=="lists"&&page==id){playlistId=null;renaming=false}
                        adding=false;page=id
                    },text={Text(label,maxLines=1)})}
                }
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                if(error.isNotEmpty()||snapshot.state=="error"){
                    Text(error.ifEmpty{"音频不可播放，请检查原件。"},color=colors.error,style=MaterialTheme.typography.bodySmall,maxLines=2)
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()){
                    val small=maxHeight<210.dp
                    val showTransport=maxHeight>=112.dp
                    val listState=when{
                        page=="library"->libraryScroll
                        page=="lists"&&playlist==null->playlistsScroll
                        page=="queue"->queueScroll
                        else->detailsScroll
                    }
                    Column(Modifier.fillMaxSize()){
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=listState,
                            contentPadding=PaddingValues(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            when(page){
                                "library"->{
                                    item{Row(verticalAlignment=Alignment.CenterVertically){
                                        RecordSearchBox(query,{query=it},Modifier.weight(1f))
                                        RecordIcon(Icons.Rounded.Add,"导入音频"){showImport=true}
                                    }}
                                    item{Row(verticalAlignment=Alignment.CenterVertically){
                                        Text("共 "+visible.size+" 首",Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
                                        TextButton(enabled=visible.any{it.uri.isNotBlank()},onClick={play(visible.first{it.uri.isNotBlank()}.id,visible)}){Text("播放全部")}
                                    }}
                                    if(visible.isEmpty())item{Text("没有找到歌曲，试试艺人或曲评。")}
                                    items(visible,key={it.id}){t->
                                        RecordRow(t,t.id==currentId,playing,{play(t.id,visible)},{select(t)})
                                    }
                                }
                                "queue"->{
                                    item{Row(verticalAlignment=Alignment.CenterVertically){
                                        FilterChip(selected=shuffle,onClick={c?.shuffleModeEnabled=!shuffle},label={Text("随机")})
                                        Spacer(Modifier.width(8.dp))
                                        TextButton(onClick={c?.repeatMode=when(repeatMode){
                                            Player.REPEAT_MODE_OFF->Player.REPEAT_MODE_ALL
                                            Player.REPEAT_MODE_ALL->Player.REPEAT_MODE_ONE
                                            else->Player.REPEAT_MODE_OFF
                                        }}){Text(when(repeatMode){Player.REPEAT_MODE_ALL->"列表循环";Player.REPEAT_MODE_ONE->"单曲循环";else->"顺序播放"})}
                                        Spacer(Modifier.weight(1f))
                                        Text(""+(queue.indexOf(currentId.orEmpty())+1)+" / "+queue.size,style=MaterialTheme.typography.labelSmall)
                                    }}
                                    item{
                                        val lyric=snapshot.lyrics
                                        if(lyric!=null)Column(Modifier.padding(horizontal=10.dp,vertical=6.dp)){
                                            lyric.previous?.let{Text(it.text,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)}
                                            lyric.current?.let{Text(it.text,style=MaterialTheme.typography.titleMedium,color=colors.primary)}
                                            lyric.next?.let{Text(it.text,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)}
                                        }
                                        if(shuffle)Text("下方为原队列顺序，关闭随机后可指定下一首。",style=MaterialTheme.typography.bodySmall)
                                        if(queue.isEmpty())Text("从曲库或歌单选一首歌开始。")
                                    }
                                    items(queue,key={it}){id->
                                        catalog[id]?.let{t->
                                            RecordRow(t,id==currentId,playing,{playQueue(id)},{select(t)}){
                                                if(id!=currentId)RecordIcon(Icons.Rounded.RemoveCircleOutline,"从队列移除 "+t.title){
                                                    c?.let{player->
                                                        val index=(0 until player.mediaItemCount).indexOfFirst{player.getMediaItemAt(it).mediaId==id}
                                                        if(index>=0&&player.currentMediaItem?.mediaId!=id)player.removeMediaItem(index)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    item{Row(verticalAlignment=Alignment.CenterVertically){
                                        Text("音量");Slider(value=volume,onValueChange={c?.volume=it;volume=it},modifier=Modifier.weight(1f))
                                    }}
                                }
                                "lists"->if(playlist==null){
                                    item{
                                        TextButton(onClick={newName=""}){Icon(Icons.Rounded.Add,null);Text("新建歌单")}
                                        if(playlists.isEmpty())Text("创建歌单后可以直接勾选曲目。",style=MaterialTheme.typography.bodySmall)
                                    }
                                    items(playlists,key={it.id}){p->
                                        ListItem(headlineContent={Text(p.name)},supportingContent={Text(p.track_ids.size.toString()+" 首")},
                                            leadingContent={Icon(Icons.Rounded.QueueMusic,null)},modifier=Modifier.clickable{playlistId=p.id;playlistName=p.name;renaming=false})
                                    }
                                }else if(adding){
                                    item{Row(verticalAlignment=Alignment.CenterVertically){
                                        RecordSearchBox(addQuery,{addQuery=it},Modifier.weight(1f))
                                        TextButton(onClick={adding=false}){Text("完成")}
                                    }}
                                    items(recordSearch(tracks,addQuery),key={it.id}){t->
                                        val present=t.id in playlist.track_ids
                                        ListItem(headlineContent={Text(t.title)},supportingContent={Text(t.artist.ifBlank{t.version})},
                                            trailingContent={Icon(if(present)Icons.Rounded.Check else Icons.Rounded.Add,if(present)"已加入" else "加入")},
                                            modifier=Modifier.clickable(enabled=!present){editPlaylist{store.savePlaylist(playlist.id,playlist.name,playlist.track_ids+t.id)}})
                                    }
                                }else{
                                    val q=playlist.track_ids.mapNotNull(catalog::get)
                                    item{
                                        if(renaming)Row(verticalAlignment=Alignment.CenterVertically){
                                            OutlinedTextField(value=playlistName,onValueChange={playlistName=it.take(100)},modifier=Modifier.weight(1f),singleLine=true,label={Text("歌单名称")})
                                            TextButton(onClick={editPlaylist{store.savePlaylist(playlist.id,playlistName,playlist.track_ids);renaming=false}}){Text("保存")}
                                        }else Row(verticalAlignment=Alignment.CenterVertically){
                                            Text(playlist.name,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                                            RecordIcon(Icons.Rounded.Edit,"重命名"){playlistName=playlist.name;renaming=true}
                                            RecordIcon(Icons.Rounded.DeleteOutline,"删除歌单"){confirmDelete=true}
                                        }
                                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                            Button(onClick={play(q.first{it.uri.isNotBlank()}.id,q)},enabled=q.any{it.uri.isNotBlank()}){Text("播放歌单")}
                                            OutlinedButton(onClick={adding=true;addQuery=""}){Text("添加歌曲")}
                                        }
                                        Text("播放会替换队列，整理歌单不会中断当前播放。",style=MaterialTheme.typography.bodySmall)
                                    }
                                    itemsIndexed(q,key={_,t->t.id}){i,t->
                                        fun swap(j:Int)=editPlaylist{
                                            val ids=playlist.track_ids.toMutableList()
                                            java.util.Collections.swap(ids,i,j)
                                            store.savePlaylist(playlist.id,playlist.name,ids)
                                        }
                                        Row(verticalAlignment=Alignment.CenterVertically){
                                            Text(t.title,Modifier.weight(1f).clickable{play(t.id,q)}.heightIn(min=48.dp).padding(vertical=12.dp),maxLines=2,overflow=TextOverflow.Ellipsis)
                                            RecordIcon(Icons.Rounded.KeyboardArrowUp,"上移 "+t.title,i>0){swap(i-1)}
                                            RecordIcon(Icons.Rounded.KeyboardArrowDown,"下移 "+t.title,i<q.lastIndex){swap(i+1)}
                                            RecordIcon(Icons.Rounded.RemoveCircleOutline,"从歌单移除 "+t.title){removeId=t.id}
                                        }
                                    }
                                }
                                else->item{
                                    Text("本机曲库",style=MaterialTheme.typography.titleMedium)
                                    Row(verticalAlignment=Alignment.CenterVertically){
                                        Text("侧栏显示光碟机",Modifier.weight(1f))
                                        Switch(sidebar,onCheckedChange={sidebar=it;store.setSidebarVisible(it)})
                                    }
                                    Text("音量")
                                    Slider(value=volume,onValueChange={c?.volume=it;volume=it})
                                    TextButton(onClick={showImport=true}){Text("导入音乐")}
                                    Text("音频与歌词留在本机。曲名、歌词与曲评可从歌曲右侧的更多按钮编辑。",style=MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if(showTransport)RecordTransport(snapshot,playing,c!=null,c?.hasPreviousMediaItem()==true,c?.hasNextMediaItem()==true,small,
                            {page="queue"},{c?.seekToPreviousMediaItem()},{toggle()},{c?.seekToNextMediaItem()},{c?.seekTo(it)})
                    }
                }
            }
        }
    }
    if(showImport)AlertDialog(onDismissRequest={showImport=false},title={Text("导入音频")},text={
        Column{
            Text("可多选。保存副本会占用本机空间，引用原件需要持续保留读取权限。")
            TextButton(enabled=!busy,onClick={reference=false;showImport=false;importer.launch(arrayOf("audio/*"))}){Text("保存副本")}
            TextButton(enabled=!busy,onClick={reference=true;showImport=false;importer.launch(arrayOf("audio/*"))}){Text("引用原件")}
        }
    },confirmButton={TextButton(onClick={showImport=false}){Text("取消")}})
    newName?.let{name->
        AlertDialog(onDismissRequest={newName=null},title={Text("新建歌单")},text={
            OutlinedTextField(name,{newName=it.take(100)},label={Text("歌单名称")},singleLine=true)
        },confirmButton={TextButton(enabled=name.isNotBlank(),onClick={editPlaylist{
            val p=store.savePlaylist(null,name,if(picking)listOfNotNull(more) else emptyList())
            newName=null
            if(picking)picking=false else {
                playlistId=p.id;playlistName=p.name;renaming=false;page="lists"
                adding=true;addQuery=""
            }
        }}){Text("创建")}},dismissButton={TextButton(onClick={newName=null}){Text("取消")}})
    }
    more?.let{catalog[it]}?.let{t->
        var edit by remember(t.id){mutableStateOf("")}
        var title by remember(t.id){mutableStateOf(t.title)}
        var artist by remember(t.id){mutableStateOf(t.artist)}
        var exit by remember{mutableStateOf(false)}
        fun changed()=title!=t.title||artist!=t.artist||lyricText!=RecordsContract.editable(t)||reviewText.isNotBlank()
        fun dismiss(){
            when{
                picking->picking=false
                edit.isNotEmpty()->edit=""
                changed()->exit=true
                else->more=null
            }
        }
        Dialog(onDismissRequest={dismiss()},properties=DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.widthIn(max=580.dp).fillMaxWidth().padding(12.dp).imePadding(),shape=MaterialTheme.shapes.extraLarge){
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        if(picking||edit.isNotEmpty())RecordIcon(Icons.AutoMirrored.Rounded.ArrowBack,"返回"){dismiss()}
                        Text(t.title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                        RecordIcon(Icons.Rounded.Close,"关闭"){dismiss()}
                    }
                    if(error.isNotBlank())Text(error,color=colors.error,style=MaterialTheme.typography.bodySmall)
                    key(edit,picking){
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                            if(picking){
                                TextButton(onClick={newName=""}){Text("新建歌单并加入")}
                                for(p in playlists){
                                    val added=t.id in p.track_ids
                                    OutlinedButton(enabled=!added,modifier=Modifier.fillMaxWidth(),onClick={
                                        editPlaylist{store.savePlaylist(p.id,p.name,p.track_ids+t.id);picking=false}
                                    }){Text(p.name+if(added)" · 已加入" else "")}
                                }
                            }else when(edit){
                                "info"->{
                                    OutlinedTextField(title,{title=it.take(200)},label={Text("曲名")},singleLine=true,modifier=Modifier.fillMaxWidth())
                                    OutlinedTextField(artist,{artist=it.take(200)},label={Text("艺人")},singleLine=true,modifier=Modifier.fillMaxWidth())
                                    Button(enabled=!busy&&title.isNotBlank(),onClick={
                                        try{store.update(t.id){it.copy(title=title.trim(),artist=artist.trim())};tracks=store.tracks();title=title.trim();artist=artist.trim();error="";edit=""}
                                        catch(_:Exception){error="信息未保存，请重试。"}
                                    }){Text("保存信息")}
                                    TextButton(enabled=!busy,onClick={cover.launch(arrayOf("image/jpeg","image/png","image/webp"))}){Text(if(t.cover==null)"导入封面" else "更换封面")}
                                    if(!t.uri.startsWith("asset:")){
                                        Text(if(t.uri.isBlank())"原件缺失，请重新定位" else if(t.uri.startsWith("content:"))"引用原件" else "本机副本")
                                        TextButton(enabled=!busy,onClick={locateReference=false;locate.launch(arrayOf("audio/*"))}){Text("重新定位 · 保存副本")}
                                        TextButton(enabled=!busy,onClick={locateReference=true;locate.launch(arrayOf("audio/*"))}){Text("重新定位 · 引用原件")}
                                        TextButton(enabled=!busy,onClick={deleteTrackId=t.id}){Text("删除曲目",color=colors.error)}
                                    }
                                }
                                "lyrics"->{
                                    TextButton(enabled=!busy,onClick={textFile.launch(arrayOf("*/*"))}){Text("导入 LRC 或 TXT 到编辑框")}
                                    OutlinedTextField(lyricText,{lyricText=it},label={Text("LRC 或普通歌词")},modifier=Modifier.fillMaxWidth(),minLines=4,maxLines=9)
                                    Row(verticalAlignment=Alignment.CenterVertically){
                                        TextButton(onClick={if(t.id==currentId)toggle() else play(t.id)}){Text(if(t.id==currentId&&playing)"暂停" else "播放此曲")}
                                        Text(if(t.id==currentId)recordTime(snapshot.position_ms) else "先播放此曲再校准")
                                    }
                                    OutlinedTextField(line,{line=it.filter(Char::isDigit).take(6)},label={Text("校准行号，从 1 开始")},singleLine=true)
                                    TextButton(enabled=currentId==t.id&&duration>0,onClick={
                                        try{
                                            val index=(line.toIntOrNull()?:0)-1
                                            val player=requireNotNull(controller)
                                            check(player.currentMediaItem?.mediaId==t.id){"当前曲目已切换"}
                                            lyricText=RecordsContract.stampLine(lyricText,index,player.currentPosition)
                                            line=(index+2).toString();error=""
                                        }catch(e:Exception){error=e.message?:"校准失败"}
                                    }){Text("本行对齐当前时间")}
                                    Button(enabled=!busy,onClick={
                                        try{store.saveLyrics(t.id,lyricText);tracks=store.tracks();error="";edit=""}
                                        catch(e:Exception){error=e.message?:"歌词保存失败"}
                                    }){Text("保存歌词")}
                                }
                                "review"->{
                                    OutlinedTextField(reviewText,{reviewText=it.take(4000)},label={Text("曲评 · 最多 4000 字")},modifier=Modifier.fillMaxWidth(),minLines=2,maxLines=5)
                                    Button(enabled=!busy&&reviewText.isNotBlank(),onClick={
                                        try{store.addReview(t.id,reviewText);tracks=store.tracks();reviewText="";error=""}
                                        catch(e:Exception){error=e.message?:"保存失败"}
                                    }){Text("保存曲评")}
                                    for(r in t.reviews.asReversed()){
                                        Text((r.model_version?:r.author)+" · "+r.created_at.take(10),style=MaterialTheme.typography.labelSmall)
                                        Text(r.body)
                                    }
                                }
                                else->{
                                    TextButton(enabled=c!=null&&t.id!=currentId&&!shuffle&&currentId!=null&&t.uri.isNotBlank(),onClick={nextUp(t,changed())}){
                                        Text(if(shuffle)"下一首播放 · 请先关闭随机" else "下一首播放")
                                    }
                                    TextButton(onClick={picking=true}){Text("加入歌单")}
                                    HorizontalDivider()
                                    TextButton(onClick={edit="info"}){Text("信息与封面")}
                                    TextButton(onClick={edit="lyrics"}){Text("歌词与校准")}
                                    TextButton(onClick={edit="review"}){Text("曲评 · "+t.reviews.size)}
                                }
                            }
                        }
                    }
                }
            }
        }
        if(exit)AlertDialog(onDismissRequest={exit=false},title={Text("放弃未保存的修改？")},
            confirmButton={TextButton(onClick={lyricId=null;more=null}){Text("放弃")}},
            dismissButton={TextButton(onClick={exit=false}){Text("继续编辑")}})
    }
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
                    if(lyricId==id){lyricId=null;more=null;lyricText="";reviewText=""}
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
