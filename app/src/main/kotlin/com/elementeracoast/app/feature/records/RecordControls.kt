package com.elementeracoast.app.feature.records

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale

internal fun recordTime(ms:Long?):String = if(ms==null||ms<0L)"–:––"
    else String.format(Locale.ROOT,"%d:%02d",ms/60000,ms/1000%60)

internal fun recordSearch(tracks:List<RecordTrack>,raw:String):List<RecordTrack> {
    val q=raw.trim()
    return if(q.isEmpty())tracks else tracks.filter { t ->
        t.title.contains(q,true)||t.artist.contains(q,true)||t.version.contains(q,true)||t.reviews.any{it.body.contains(q,true)}
    }
}

internal fun recordNextIndex(queue:List<String>,current:String?,id:String):Int? {
    if(current==null||current==id||current !in queue)return null
    return (queue-id).indexOf(current)+1
}

@Composable internal fun RecordIcon(icon:ImageVector,label:String,enabled:Boolean=true,onClick:()->Unit) {
    IconButton(onClick=onClick,enabled=enabled){ Icon(icon,contentDescription=label) }
}

@Composable internal fun RecordRow(
    track:RecordTrack,selected:Boolean,playing:Boolean,onPlay:()->Unit,onMore:()->Unit,
    before:(@Composable ()->Unit)?=null
){
    val colors=MaterialTheme.colorScheme
    Surface(shape=MaterialTheme.shapes.medium,color=if(selected)colors.secondaryContainer else colors.surface){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Row(Modifier.weight(1f).clickable(onClick=onPlay).heightIn(min=64.dp).padding(start=10.dp,end=4.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Icon(if(selected&&playing)Icons.Rounded.GraphicEq else Icons.Rounded.Album,
                    if(selected)"当前曲目" else null,tint=if(selected)colors.primary else colors.outline)
                Column(Modifier.weight(1f)){
                    Text(track.title,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
                    Text(listOfNotNull(track.artist.ifBlank{null},track.version.takeIf{it!="local"&&it.isNotBlank()},
                        if(track.uri.isBlank())"原件缺失" else track.duration_ms?.let(::recordTime)).joinToString(" · ").ifEmpty{"本地音乐"},
                        maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                }
            }
            before?.invoke()
            RecordIcon(Icons.Rounded.MoreHoriz,"更多 · "+track.title,onClick=onMore)
        }
    }
}

@Composable internal fun RecordTransport(
    snap:PlaybackSnapshot,playing:Boolean,connected:Boolean,canPrev:Boolean,canNext:Boolean,compact:Boolean,
    open:()->Unit,prev:()->Unit,toggle:()->Unit,next:()->Unit,seek:(Long)->Unit
){
    val duration=(snap.duration_ms?:0L).coerceAtLeast(0L)
    var dragging by remember(snap.track_id){mutableStateOf<Long?>(null)}
    val position=(dragging?:snap.position_ms?:0L).coerceIn(0L,duration)
    val colors=MaterialTheme.colorScheme
    Surface(color=colors.surfaceContainerHigh,shape=MaterialTheme.shapes.large){
        Column(Modifier.fillMaxWidth().padding(horizontal=8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f).clickable(onClick=open).heightIn(min=52.dp).padding(start=6.dp),verticalArrangement=Arrangement.Center){
                    Text(snap.title?:"尚未选曲",style=MaterialTheme.typography.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(when(snap.state){"buffering"->"缓冲中";"ended"->"已播完";"error"->"播放失败";else->recordTime(position)+" / "+recordTime(snap.duration_ms)},
                        style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant,maxLines=1)
                }
                RecordIcon(Icons.Rounded.SkipPrevious,"上一首",canPrev,prev)
                FilledIconButton(enabled=connected,onClick=toggle){
                    Icon(if(playing)Icons.Rounded.Pause else Icons.Rounded.PlayArrow,if(playing)"暂停" else "播放")
                }
                RecordIcon(Icons.Rounded.SkipNext,"下一首",canNext,next)
            }
            if(!compact)Slider(value=position.toFloat(),onValueChange={dragging=it.toLong()},valueRange=0f..duration.coerceAtLeast(1L).toFloat(),
                onValueChangeFinished={dragging?.let(seek);dragging=null},enabled=connected&&duration>0,
                modifier=Modifier.fillMaxWidth().semantics{contentDescription="播放进度"})
        }
    }
}

@Composable internal fun RecordSearchBox(text:String,change:(String)->Unit,modifier:Modifier){
    OutlinedTextField(value=text,onValueChange=change,singleLine=true,modifier=modifier,shape=MaterialTheme.shapes.extraLarge,
        leadingIcon={Icon(Icons.Rounded.Search,null)},trailingIcon={if(text.isNotEmpty())RecordIcon(Icons.Rounded.Close,"清除搜索"){change("")}},
        placeholder={Text("歌名、艺人或曲评",maxLines=1,overflow=TextOverflow.Ellipsis)})
}
