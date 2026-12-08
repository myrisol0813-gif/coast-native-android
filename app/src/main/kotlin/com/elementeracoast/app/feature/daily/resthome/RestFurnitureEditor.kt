package com.elementeracoast.app.feature.daily.resthome
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.elementeracoast.app.core.model.RestFurniture
import com.elementeracoast.app.core.model.RestHomeContract
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

@Composable
internal fun FurnitureCanvas(cache:RestHomeRenderCache,room:String,rows:List<RestHomeContract.Instance>,selected:String?,onMove:(String,Double,Double)->Unit,onSelect:(String)->Unit){
    var width by remember{mutableIntStateOf(0)}
    var frame by remember{mutableStateOf<RestHomeRenderCache.Frame?>(null)}
    var failure by remember{mutableStateOf(false)}
    LaunchedEffect(cache,room,rows,width){
        if(width<=0)return@LaunchedEffect
        failure=false
        try{frame=cache.render(room,null,width,layout=rows)}catch(e:CancellationException){throw e}catch(e:Exception){failure=true}
    }
    var dragging by remember{mutableStateOf<String?>(null)}
    var dx by remember{mutableDoubleStateOf(0.0)};var dy by remember{mutableDoubleStateOf(0.0)}
    val p=remember{android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)}
    if(failure)Text("家具原画无法绘制；未替换素材。")
    Canvas(Modifier.fillMaxWidth().aspectRatio(1.05f).onSizeChanged{width=it.width}.pointerInput(frame){
        detectTapGestures{tap->val fr=frame?:return@detectTapGestures
            val x=tap.x/size.width*fr.plan.width;val y=tap.y/size.height*fr.plan.height
            fr.layers.asReversed().map{it.plan}.firstOrNull{it.assetId!=null&&x>=it.x&&x<=it.x+it.width&&y>=it.y&&y<=it.y+it.height}?.let{onSelect(it.id)}
        }
    }.pointerInput(frame){
        detectDragGesturesAfterLongPress(onDragStart={tap->
            val fr=frame
            if(fr!=null){val x=tap.x/size.width*fr.plan.width;val y=tap.y/size.height*fr.plan.height;dragging=fr.layers.asReversed().map{it.plan}.firstOrNull{it.assetId!=null&&x>=it.x&&x<=it.x+it.width&&y>=it.y&&y<=it.y+it.height}?.id;dragging?.let(onSelect);dx=0.0;dy=0.0}
        },onDrag={change,amount->if(dragging!=null){change.consume();val fr=frame;if(fr!=null){dx+=amount.x/size.width*fr.plan.width;dy+=amount.y/size.height*fr.plan.height}}},onDragEnd={dragging?.let{onMove(it,dx,dy)};dragging=null;dx=0.0;dy=0.0},onDragCancel={dragging=null;dx=0.0;dy=0.0})
    }){
        val fr=frame?:return@Canvas;val sx=size.width/fr.plan.width;val sy=size.height/fr.plan.height
        drawIntoCanvas{canvas->val native=canvas.nativeCanvas
            for(l in fr.layers){val a=l.plan;val x=a.x+if(a.id==dragging)dx else 0.0;val y=a.y+if(a.id==dragging)dy else 0.0;val r=android.graphics.RectF((x*sx).toFloat(),(y*sy).toFloat(),((x+a.width)*sx).toFloat(),((y+a.height)*sy).toFloat());val save=native.save();if(a.mirror)native.scale(-1f,1f,r.centerX(),r.centerY());native.drawBitmap(l.bitmap,null,r,p);native.restoreToCount(save)}
        }
        fr.layers.firstOrNull{it.plan.id==selected}?.plan?.let{a->drawRect(Color(0xFFB69B65),androidx.compose.ui.geometry.Offset((a.x*sx).toFloat(),(a.y*sy).toFloat()),androidx.compose.ui.geometry.Size((a.width*sx).toFloat(),(a.height*sy).toFloat()),style=androidx.compose.ui.graphics.drawscope.Stroke(2f))}
    }
}
@OptIn(ExperimentalMaterial3Api::class,androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun RestFurnitureEditor(art:RestHomeArtwork,cache:RestHomeRenderCache,repo:RestFurnitureRepository,room:String,receipt:RestFurnitureRepository.Receipt,onClose:()->Unit){
    var value by remember{mutableStateOf(receipt.layout?:RestFurniture.Layout(room,1,art.loaded.layouts.getValue(room)))}
    var selected by remember{mutableStateOf(value.instances.lastOrNull()?.id)}
    var undo by remember{mutableStateOf<List<RestFurniture.Layout>>(emptyList())}
    var message by remember{mutableStateOf("单房间 1,700,000 UTF-8 字节；保存后生效。")}
    var busy by remember{mutableStateOf(false)}
    var confirm by remember{mutableStateOf<String?>(null)}
    var library by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun change(rows:List<RestHomeContract.Instance>){if(busy)return;try{val next=RestFurniture.validate(art.catalog,value.copy(instances=rows));undo=(undo+value).takeLast(64);value=next}catch(e:Exception){message=e.message?:"布置无效"}}
    val current=value.instances.firstOrNull{it.id==selected}
    fun patch(fn:(RestHomeContract.Instance)->RestHomeContract.Instance){change(value.instances.map{if(it.id==selected)fn(it)else it})}
    Column(Modifier.fillMaxSize().padding(10.dp)){
        FurnitureCanvas(cache,room,value.instances,selected,onMove={id,dx,dy->change(value.instances.map{if(it.id==id)it.copy(x=it.x+dx,y=it.y+dy)else it})}){selected=it}
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            Button(enabled=!busy,onClick={busy=true;scope.launch{try{repo.save(receipt.revision,value);onClose()}catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:"保存未确认"}finally{busy=false}}}){Text("保存")}
            TextButton(enabled=!busy,onClick=onClose){Text("取消")}
            TextButton(enabled=undo.isNotEmpty()&&!busy,onClick={value=undo.last();undo=undo.dropLast(1)}){Text("撤销")}
            TextButton(enabled=!busy,onClick={confirm="reset"}){Text("恢复默认")}
        }
        Text(message,style=MaterialTheme.typography.labelSmall)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(4.dp)){
            TextButton(onClick={library=true}){Text("添置家具 · 55 件母版")}
            DropdownMenu(expanded=library,onDismissRequest={library=false}){
                art.catalog.furniture.forEach{(id,a)->DropdownMenuItem(text={Text(a.name.ifBlank{id})},onClick={
                    val r=art.catalog.rooms.getValue(room);val key="f-"+java.util.UUID.randomUUID();change(value.instances+RestHomeContract.Instance(key,id,art.catalog.version,r.width/2-a.width*.25,r.height/2-a.height*.25,.5));selected=key;library=false
                })}
            }
            Text("图层（前景在前）")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){for(i in value.instances.asReversed())FilterChip(selected=selected==i.id,onClick={selected=i.id},label={Text(art.catalog.furniture.getValue(i.assetId).name+(if(i.visible)"" else " · 隐藏"))})}
            if(current!=null){
                key(current.id){
                    var x by remember(current.x){mutableStateOf(current.x.toString())};var y by remember(current.y){mutableStateOf(current.y.toString())};var scale by remember(current.scale){mutableStateOf(current.scale.toString())}
                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        OutlinedTextField(x,{x=it},label={Text("横向")},modifier=Modifier.weight(1f),singleLine=true)
                        OutlinedTextField(y,{y=it},label={Text("纵向")},modifier=Modifier.weight(1f),singleLine=true)
                        OutlinedTextField(scale,{scale=it},label={Text("比例")},modifier=Modifier.weight(1f),singleLine=true)
                    }
                    TextButton(onClick={val a=x.toDoubleOrNull();val b=y.toDoubleOrNull();val c=scale.toDoubleOrNull();if(a!=null&&b!=null&&c!=null)patch{it.copy(x=a,y=b,scale=c)}else message="请输入有效数字"}){Text("应用位置与比例")}
                }
                FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    FilterChip(selected=current.mirror,onClick={patch{it.copy(mirror=!it.mirror)}},label={Text("镜像")})
                    FilterChip(selected=!current.visible,onClick={patch{it.copy(visible=!it.visible)}},label={Text("隐藏")})
                    for((label,delta) in listOf("上移" to 1,"下移" to -1,"置顶" to 1000000,"置底" to -1000000))TextButton(onClick={val rows=value.instances.toMutableList();val i=rows.indexOfFirst{it.id==selected};val a=rows.removeAt(i);rows.add((i+delta).coerceIn(0,rows.size),a);change(rows)}){Text(label)}
                    TextButton(onClick={confirm="delete"}){Text("删除")}
                }
                for((k,slot) in art.catalog.furniture.getValue(current.assetId).colorSlots){
                    var c by remember(current.id,k,current.colors[k]){mutableStateOf(current.colors[k]?:slot.getValue("base"))}
                    Row{OutlinedTextField(c,{c=it},label={Text(k)},singleLine=true,modifier=Modifier.weight(1f));TextButton(onClick={patch{it.copy(colors=it.colors+(k to c))}}){Text("应用")}}
                }
                if(current.colors.isNotEmpty())TextButton(onClick={patch{it.copy(colors=emptyMap())}}){Text("恢复原色")}
                Text("家具功能关联")
                FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    FilterChip(selected=current.association==null,onClick={patch{it.copy(association=null)}},label={Text("不关联")})
                    for((k,label) in RestFurniture.associations)FilterChip(selected=current.association==k,onClick={patch{it.copy(association=k)}},label={Text(label)})
                }
            }
        }
    }
    if(confirm!=null)AlertDialog(onDismissRequest={confirm=null},title={Text(if(confirm=="reset")"恢复本房间默认布置？" else "删除此家具？")},text={Text("只修改本房间草稿，不删除关联原文。")},confirmButton={TextButton(onClick={if(confirm=="reset")change(art.loaded.layouts.getValue(room))else{change(value.instances.filter{it.id!=selected});selected=null};confirm=null}){Text("确认")}},dismissButton={TextButton(onClick={confirm=null}){Text("取消")}})
}
