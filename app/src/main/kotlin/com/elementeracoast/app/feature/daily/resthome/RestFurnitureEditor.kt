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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.elementeracoast.app.feature.daily.SideRoomsRepository
import kotlinx.serialization.json.*
import kotlin.math.roundToInt
import com.elementeracoast.app.core.model.RestFurniture
import com.elementeracoast.app.core.model.RestHomeContract
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun FurnitureCanvas(cache:RestHomeRenderCache,room:String,aspect:Float,rows:List<RestHomeContract.Instance>,selected:String?,onMove:(String,Double,Double)->Unit,onSelect:(String)->Unit){
    var width by remember{mutableIntStateOf(0)}
    var frame by remember{mutableStateOf<RestHomeRenderCache.Frame?>(null)}
    var failure by remember{mutableStateOf<String?>(null)}
    var renderStage by remember{mutableStateOf("waiting_size")}
    LaunchedEffect(cache,room,rows,width){
        if(width<=0)return@LaunchedEffect
        failure=null;frame=null;renderStage="rendering"
        try{
            frame=cache.render(room,null,width,layout=rows)
            renderStage="ready"
        }catch(e:CancellationException){throw e}
        catch(e:Exception){failure=RestHomeObservation.category(e);renderStage="error"}
        catch(e:LinkageError){failure=RestHomeObservation.category(e);renderStage="error"}
    }
    var dragging by remember{mutableStateOf<String?>(null)}
    var dx by remember{mutableDoubleStateOf(0.0)};var dy by remember{mutableDoubleStateOf(0.0)}
    val p=remember{android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)}
    failure?.let{Text("家具原画无法绘制（"+it+"）；未替换素材。")}
    val canvasState="ready="+(frame!=null&&failure==null)+";width="+width+";phase="+renderStage+
        ";layers="+(frame?.layers?.size?:0)+";category="+failure.orEmpty()
    Box(Modifier.fillMaxWidth().aspectRatio(aspect).onSizeChanged{width=it.width}.testTag("rest_furniture_canvas").semantics{
        testTagsAsResourceId=true;contentDescription="家具原画编辑画面";stateDescription=canvasState
    }){
    Canvas(Modifier.fillMaxSize().pointerInput(frame){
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
}
@OptIn(ExperimentalMaterial3Api::class,androidx.compose.foundation.layout.ExperimentalLayoutApi::class,ExperimentalComposeUiApi::class)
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
    val context=LocalContext.current.applicationContext;val side=remember(context){SideRoomsRepository.production(context)}
    fun change(rows:List<RestHomeContract.Instance>){if(busy)return;try{val next=RestFurniture.validate(art.catalog,value.copy(instances=rows));undo=(undo+value).takeLast(64);value=next}catch(e:Exception){message=e.message?:"布置无效"}}
    val current=value.instances.firstOrNull{it.id==selected}
    fun patch(fn:(RestHomeContract.Instance)->RestHomeContract.Instance){change(value.instances.map{if(it.id==selected)fn(it)else it})}
    val optionsScroll=rememberScrollState()
    val dimensions=art.catalog.rooms.getValue(room)
    Column(Modifier.fillMaxSize().padding(10.dp).semantics{testTagsAsResourceId=true}){
        FurnitureCanvas(cache,room,(dimensions.width/dimensions.height).toFloat(),value.instances,selected,onMove={id,dx,dy->change(value.instances.map{if(it.id==id)it.copy(x=it.x+dx,y=it.y+dy)else it})}){selected=it}
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            Button(modifier=Modifier.testTag("rest_furniture_save"),enabled=!busy,onClick={busy=true;scope.launch{try{repo.save(receipt.revision,value);onClose()}catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:"保存未确认"}finally{busy=false}}}){Text("保存")}
            TextButton(modifier=Modifier.testTag("rest_furniture_cancel"),enabled=!busy,onClick=onClose){Text("取消")}
            TextButton(modifier=Modifier.testTag("rest_furniture_undo"),enabled=undo.isNotEmpty()&&!busy,onClick={value=undo.last();undo=undo.dropLast(1)}){Text("撤销")}
            TextButton(enabled=!busy,onClick={confirm="reset"}){Text("恢复默认")}
        }
        Text(message,style=MaterialTheme.typography.labelSmall)
        val optionsState="scroll="+optionsScroll.value+";max="+optionsScroll.maxValue+";moving="+optionsScroll.isScrollInProgress+";revision="+value.revision+";selected="+selected.orEmpty()+";order="+value.instances.joinToString(","){it.id}+";x="+(current?.x?:0.0)+";y="+(current?.y?:0.0)
        Column(Modifier.weight(1f).verticalScroll(optionsScroll).testTag("rest_furniture_options").semantics{
            testTagsAsResourceId=true;contentDescription="家具编辑选项";stateDescription=optionsState
        },verticalArrangement=Arrangement.spacedBy(4.dp)){
            TextButton(onClick={library=true}){Text("添置家具 · 55 件母版")}
            DropdownMenu(expanded=library,onDismissRequest={library=false}){
                art.catalog.furniture.forEach{(id,a)->DropdownMenuItem(text={Text(a.name.ifBlank{id})},onClick={
                    val r=art.catalog.rooms.getValue(room);val key="f-"+java.util.UUID.randomUUID();change(value.instances+RestHomeContract.Instance(key,id,art.catalog.version,r.width/2-a.width*.25,r.height/2-a.height*.25,.5));selected=key;library=false
                })}
            }
            Text("图层（前景在前）")
            val density=LocalDensity.current
            Column(Modifier.fillMaxWidth().heightIn(max=160.dp).verticalScroll(rememberScrollState())){
                for(i in value.instances.asReversed())key(i.id){
                    var dy by remember{mutableFloatStateOf(0f)}
                    Row(Modifier.fillMaxWidth().height(40.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        FilterChip(selected=selected==i.id,onClick={selected=i.id},label={Text(art.catalog.furniture.getValue(i.assetId).name+(if(i.visible)"" else " · 隐藏"))},modifier=Modifier.weight(1f))
                        Box(Modifier.size(40.dp).testTag("rest_furniture_order_"+i.id).semantics{contentDescription="拖动图层 "+i.id}.pointerInput(value.instances,i.id){detectDragGesturesAfterLongPress(onDragStart={dy=0f;selected=i.id},onDrag={c,a->c.consume();dy+=a.y},onDragEnd={
                            val list=value.instances.toMutableList();val old=list.indexOfFirst{it.id==i.id};val delta=(dy/with(density){40.dp.toPx()}).roundToInt()
                            if(old>=0&&delta!=0){val row=list.removeAt(old);list.add((old-delta).coerceIn(0,list.size),row);change(list)};dy=0f
                        },onDragCancel={dy=0f})},contentAlignment=androidx.compose.ui.Alignment.Center){Text("↕")}
                    }
                }
            }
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
                    Row{OutlinedTextField(c,{c=it},label={Text(k)},singleLine=true,modifier=Modifier.weight(1f).testTag("rest_furniture_color_"+k));TextButton(modifier=Modifier.testTag("rest_furniture_apply_"+k),onClick={patch{it.copy(colors=it.colors+(k to c))}}){Text("应用")}}
                }
                if(current.colors.isNotEmpty())TextButton(onClick={patch{it.copy(colors=emptyMap())}}){Text("恢复原色")}
                Text("家具功能关联")
                FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    FilterChip(selected=current.association==null,onClick={patch{it.copy(association=null,targetId=null)}},label={Text("不关联")})
                    for((k,label) in RestFurniture.associations)FilterChip(modifier=Modifier.testTag("rest_furniture_association_"+k),selected=current.association==k,onClick={patch{it.copy(association=k,targetId=if(it.association==k)it.targetId else null)}},label={Text(label)})
                }
                if(current.association in setOf("library","vault")){
                    val kind=requireNotNull(current.association)
                    var picker by remember(current.id,kind){mutableStateOf(false)}
                    Text(current.targetId?.let{"已关联 ID · "+it}?:"未选具体资料",style=MaterialTheme.typography.labelSmall)
                    TextButton(modifier=Modifier.testTag("rest_furniture_target_picker"),onClick={picker=true}){Text("选择具体资料")}
                    if(current.targetId!=null)TextButton(onClick={patch{it.copy(targetId=null)}}){Text("只打开页面")}
                    if(picker)FurnitureTargetPicker(side,kind,current.targetId,{picker=false}){id->patch{it.copy(targetId=id)};picker=false}
                }
            }
        }
    }
    if(confirm!=null)AlertDialog(onDismissRequest={confirm=null},title={Text(if(confirm=="reset")"恢复本房间默认布置？" else "删除此家具？")},text={Text("只修改本房间草稿，不删除关联原文。")},confirmButton={TextButton(onClick={if(confirm=="reset")change(art.loaded.layouts.getValue(room))else{change(value.instances.filter{it.id!=selected});selected=null};confirm=null}){Text("确认")}},dismissButton={TextButton(onClick={confirm=null}){Text("取消")}})
}

@Composable private fun FurnitureTargetPicker(side:SideRoomsRepository,kind:String,existing:String?,onDismiss:()->Unit,onSelect:(String)->Unit){
    var query by remember{mutableStateOf("")};var submitted by remember{mutableStateOf("")};var rows by remember{mutableStateOf<List<JsonObject>>(emptyList())};var next by remember{mutableStateOf("")};var status by remember{mutableStateOf("读取实际资料…")};val scope=rememberCoroutineScope()
    fun field(v:JsonObject,k:String)=v[k]?.jsonPrimitive?.contentOrNull.orEmpty()
    suspend fun load(cursor:String=""){
        try{
            val result=if(kind=="library")side.books()else side.vaultTreasures(query=submitted,cursor=cursor)
            val items=(result[if(kind=="library")"books" else "items"] as? JsonArray).orEmpty().map{it.jsonObject}.filter{kind!="library"||field(it,"title").contains(submitted,true)}
            rows=if(cursor.isBlank())items else rows+items;next=field(result,"next_cursor");status=if(rows.isEmpty())"无可访问资料；不改已有引用。" else ""
        }catch(e:CancellationException){throw e}catch(e:Exception){status="资料未确认；不修改已有引用。"}
    }
    LaunchedEffect(kind,submitted){load()}
    AlertDialog(onDismissRequest=onDismiss,title={Text("选择具体资料")},text={
        Column(Modifier.heightIn(max=360.dp).verticalScroll(rememberScrollState())){
            OutlinedTextField(query,{query=it.take(100)},label={Text("搜索")},singleLine=true);TextButton(onClick={submitted=query}){Text("查找")}
            if(status.isNotEmpty())Text(status)
            for(v in rows){val id=field(v,"id");val title=if(kind=="library")field(v,"title")else listOf("display_name","notes","excerpt","kind").firstNotNullOfOrNull{k->field(v,k).takeIf{it.isNotBlank()}}.orEmpty();if(id.isNotBlank())TextButton(onClick={onSelect(id)}){Text((if(id==existing)"✓ " else "")+title.take(80))}}
            if(next.isNotEmpty())TextButton(onClick={scope.launch{load(next)}}){Text("下一页")}
        }
    },confirmButton={TextButton(onClick=onDismiss){Text("关闭")}})
}
