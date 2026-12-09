package com.elementeracoast.app.feature.daily.resthome

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.elementeracoast.app.core.model.RestHomeContract as Home
import com.elementeracoast.app.core.model.RestHomeEditor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import java.util.UUID

private val labels=mapOf(
    "model" to "模型形象","human" to "我的形象","idle" to "醒着","cling" to "贴贴","cheer" to "开心","sad" to "委屈","sit" to "坐坐","sleep" to "睡觉",
    "none" to "无","round" to "圆框","square" to "方框","sun" to "墨镜","mono" to "单片","tie" to "领带","bow" to "领结","scarf" to "围巾",
    "default" to "原色","gold" to "金色","snow" to "冬雪","moon" to "月雾","cream" to "奶油","black" to "黑色","blue" to "蓝色","gray" to "灰色","night" to "夜色","jade" to "青玉",
    "classic" to "经典","rockhopper" to "跳岩","macaroni" to "长冠","adelie" to "阿德利",
    "fur" to "毛色","body" to "身体","eye" to "眼睛","nose" to "鼻子","mouth" to "嘴巴","inner" to "耳内","belly" to "腹部","tail" to "尾巴","tip" to "尾尖","paw" to "爪子","blush" to "腮红","mane" to "鬃毛","streak" to "挑染","iris" to "虹膜","bodyStripe" to "条纹"
)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun RestHomeWardrobe(art:RestHomeArtwork,editor:RestHomeEditor,store:RestHomeHouseholds,
    foreground:Boolean,onSaved:(Home.Household)->Unit,onCancel:()->Unit){
    val scope=rememberCoroutineScope()
    val cache=remember(art){RestHomeRenderCache(art)}
    DisposableEffect(cache){onDispose{cache.close()}}
    var doc by remember(editor){mutableStateOf(editor.document)}
    var role by remember(editor){mutableStateOf("model")}
    var selected by remember(editor){mutableStateOf(doc.bindings.getValue(role))}
    var panel by remember{mutableStateOf("body")}
    var pose by remember{mutableStateOf(editor.pose)}
    var saving by remember{mutableStateOf(false)}
    var issue by remember{mutableStateOf<String?>(null)}
    var deleteId by remember{mutableStateOf<String?>(null)}
    var nameDraft by remember{mutableStateOf(doc.appearances.single{it.id==selected}.name)}
    var colorSlot by remember{mutableStateOf<String?>(null)}
    val optionList=rememberLazyListState()
    LaunchedEffect(panel){optionList.scrollToItem(0)}
    val selectedId=selected
    val boundId=doc.bindings.getValue(role)
    val a=doc.appearances.single{it.id==selectedId}
    val bound=boundId==selectedId
    val def=art.definitions.getValue(a.bodyId).jsonObject
    val body=art.catalog.bodies.getValue(a.bodyId)
    fun select(id:String){
        selected=id;nameDraft=doc.appearances.single{it.id==id}.name;colorSlot=null
    }
    fun mutate(edit:Home.Edit){
        if(saving)return
        try{editor.edit(edit);doc=editor.document;issue=null}
        catch(e:IllegalArgumentException){issue="形象编辑未完成；请检查名称、绑定与存储上限。"}
    }
    fun update(next:Home.Appearance){if(next!=a)mutate(Home.Edit.Put(next))}
    fun cancel(){if(!saving)onCancel()}
    BackHandler{cancel()}
    deleteId?.let{id->
        AlertDialog(onDismissRequest={deleteId=null},title={Text("删除这份形象？")},
            text={Text("只删除尚未绑定的这份配置，不删除动物母版。保存后生效。")},
            confirmButton={TextButton(onClick={
                deleteId=null
                if(id !in doc.bindings.values){
                    mutate(Home.Edit.Delete(id))
                    if(doc.appearances.none{it.id==selected})select(doc.bindings.getValue(role))
                }
            }){Text("确认删除")}},dismissButton={TextButton(onClick={deleteId=null}){Text("保留")}})
    }
    val roles: @Composable ()->Unit={
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                for(r in Home.roles)FilterChip(selected=role==r,onClick={if(!saving){role=r;select(doc.bindings.getValue(r))}},enabled=!saving,label={Text(labels.getValue(r))})
                Spacer(Modifier.weight(1f))
                TextButton(enabled=!saving,onClick={mutate(Home.Edit.HumanEnabled(!doc.humanEnabled))}){Text(if(doc.humanEnabled)"隐藏我" else "显示我")}
            }
    }
    val binding: @Composable ()->Unit={
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                Box(Modifier.weight(1f)){
                    WardrobeChoice("共享形象库",doc.appearances.map{it.id to it.name},selected,!saving,onSelect=::select)
                }
                // Binding is a single stable role operation, not an item
                // hidden behind the narrow options viewport.
                key(role,selectedId,boundId){
                    TextButton(modifier=Modifier.testTag("rest_wardrobe_bind").semantics{
                        testTagsAsResourceId=true;stateDescription="appearance="+selectedId+";binding="+boundId+";role="+role
                    },enabled=!saving&&!bound,onClick={mutate(Home.Edit.Bind(role,selectedId))}){
                        Text(if(bound)"当前已绑定" else "绑定到"+labels.getValue(role))
                    }
                }
            }
    }
    val preview: @Composable (Modifier)->Unit={previewModifier->
            Surface(modifier=previewModifier.fillMaxWidth(),shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.38f)){
                Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
                    WardrobePreview(cache,a,pose,foreground,Modifier.fillMaxSize(),"衣帽间预览")
                }
            }
    }
    val poses: @Composable ()->Unit={
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                for(action in listOf("idle","cling","cheer","sad","sit","sleep"))FilterChip(selected=pose==action,
                    enabled=!saving,onClick={editor.previewPose(action);pose=editor.pose},label={Text(labels.getValue(action))})
            }
    }
    val tabs: @Composable ()->Unit={
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                for((id,title) in listOf("body" to "身体","palette" to "配色","accessory" to "配饰"))
                    FilterChip(selected=panel==id,enabled=!saving,onClick={panel=id;colorSlot=null},
                        label={Text(title)},modifier=Modifier.weight(1f))
            }
    }
    val options: @Composable (Modifier)->Unit={optionsModifier->
            LazyColumn(optionsModifier.fillMaxWidth().testTag("rest_wardrobe_options").semantics{contentDescription="衣帽间选项";testTagsAsResourceId=true;stateDescription="panel="+panel+";selected="+(if(bound)"bound" else "unbound")+";role="+role+";count="+doc.appearances.size+";first="+optionList.firstVisibleItemIndex+";offset="+optionList.firstVisibleItemScrollOffset+";last="+(optionList.layoutInfo.visibleItemsInfo.lastOrNull()?.index?:-1)+";total="+optionList.layoutInfo.totalItemsCount+";scrolling="+optionList.isScrollInProgress},state=optionList,verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(bottom=8.dp)){
                item(key="library-name"){
                    OutlinedTextField(value=nameDraft,onValueChange={
                        if(it.length<=120){nameDraft=it;if(it.isNotBlank())update(a.copy(name=it))}
                    },modifier=Modifier.fillMaxWidth(),label={Text("名称")},singleLine=true,enabled=!saving,
                        isError=nameDraft.isBlank()||nameDraft!=a.name)
                }
                item(key="library-create"){
                    // Two short rows: the binding action must remain reachable
                    // on narrow screens without a nested horizontal gesture.
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        TextButton(modifier=Modifier.weight(1f).testTag("rest_wardrobe_new"),enabled=!saving,onClick={
                            val id=UUID.randomUUID().toString()
                            mutate(Home.Edit.Put(art.namedAppearance(a.bodyId,id,(a.name+" 新形象").take(120))))
                            if(doc.appearances.any{it.id==id})select(id)
                        }){Text("新建")}
                        TextButton(modifier=Modifier.weight(1f).testTag("rest_wardrobe_copy"),enabled=!saving,onClick={
                            val id=UUID.randomUUID().toString()
                            mutate(Home.Edit.Copy(a.id,id,(a.name+" 副本").take(120)))
                            if(doc.appearances.any{it.id==id})select(id)
                        }){Text("复制")}
                    }
                }
                item(key="library-delete"){
                    TextButton(enabled=!saving&&a.id !in doc.bindings.values,onClick={deleteId=a.id}){Text("删除")}
                }
                item(key="library-hint"){
                    Text("已绑定形象须先换绑再删除；共享形象编辑影响所有绑定。",style=MaterialTheme.typography.labelSmall)
                }
                when(panel){
                    "body"->{
                        for(row in art.bodies.keys.toList().chunked(4))item(key="bodies:"+row.first()){
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                for(id in row){
                                    val title=art.bodies.getValue(id).str("name")
                                    val thumb=remember(art,id){art.namedAppearance(id,"thumb","thumb")}
                                    Surface(shape=MaterialTheme.shapes.medium,color=if(a.bodyId==id)MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.38f),
                                        modifier=Modifier.weight(1f).clickable(enabled=!saving){
                                            if(a.bodyId!=id){
                                                update(art.namedAppearance(id,a.id,a.name));colorSlot=null
                                            }
                                        }.semantics{contentDescription="身体 "+title}){
                                        Column(horizontalAlignment=Alignment.CenterHorizontally){
                                            WardrobePreview(cache,thumb,"idle",foreground,Modifier.fillMaxWidth().height(64.dp),"")
                                            Text(title,style=MaterialTheme.typography.labelSmall,modifier=Modifier.padding(bottom=6.dp))
                                        }
                                    }
                                }
                                repeat(4-row.size){Spacer(Modifier.weight(1f))}
                            }
                        }
                    }
                    "palette"->{
                        item(key="palette-preset"){
                            WardrobeChoice("预设配色",body.palettes.map{it to (labels[it]?:it)},a.palette,!saving,tag="rest_wardrobe_palette_preset"){p->update(a.copy(palette=p,colors=emptyMap()));colorSlot=null}
                        }
                        if(body.variants.isNotEmpty())item(key="palette-variant"){WardrobeChoice("花纹",body.variants.map{it to (labels[it]?:it)},a.variant.orEmpty(),!saving){update(a.copy(variant=it))}}
                        val slots=def.getValue("slots").jsonObject
                        val palette=def.getValue("palettes").jsonObject.getValue(a.palette).jsonObject
                        for((slot,meta) in slots){
                            if(meta.jsonObject["hidden"]?.jsonPrimitive?.booleanOrNull==true)continue
                            item(key="palette-slot:"+slot){
                                val value=a.colors[slot]?:palette[slot]?.jsonPrimitive?.content?:meta.jsonObject.str("base")
                                WardrobeColorRow(labels[slot]?:slot,value,colorSlot==slot,!saving,
                                    onOpen={colorSlot=if(colorSlot==slot)null else slot},
                                    onColor={update(a.copy(colors=a.colors+(slot to it)))})
                            }
                        }
                        item(key="palette-reset"){TextButton(enabled=!saving&&a.colors.isNotEmpty(),onClick={update(a.copy(colors=emptyMap()))}){Text("恢复预设颜色")}}
                    }
                    else->{
                        item(key="accessory-glasses"){WardrobeChoice("眼镜",listOf("none","round","square","sun","mono").map{it to labels.getValue(it)},a.glasses,!saving,tag="rest_wardrobe_glasses"){update(a.copy(glasses=it))}}
                        if(body.neck)item(key="accessory-neck"){WardrobeChoice("颈饰",listOf("none","tie","bow","scarf").map{it to labels.getValue(it)},a.neck,!saving){update(a.copy(neck=it))}}
                        item(key="accessory-colors"){
                        WardrobeColorRow("眼镜颜色",a.glassesColor,colorSlot=="glasses",!saving,{colorSlot=if(colorSlot=="glasses")null else "glasses"}){update(a.copy(glassesColor=it))}
                        if(body.neck)WardrobeColorRow("颈饰颜色",a.neckColor,colorSlot=="neck",!saving,{colorSlot=if(colorSlot=="neck")null else "neck"}){update(a.copy(neckColor=it))}
                        if(def["horn"]?.jsonPrimitive?.booleanOrNull==true)WardrobeToggle("角",a.horn,!saving){update(a.copy(horn=it))}
                        if(def["sleepHat"]?.jsonPrimitive?.booleanOrNull==true)WardrobeToggle("睡帽",a.hat,!saving){update(a.copy(hat=it))}
                        if(a.bodyId=="snake")WardrobeToggle("蛇信",a.tongue,!saving){update(a.copy(tongue=it))}
                        if(a.bodyId=="lion")WardrobeToggle("鬃毛挑染",a.maneStreaks,!saving){update(a.copy(maneStreaks=it))}
                        Text("第三方徽章尚未获得公开发行核准；未自动改动既有徽章。眼镜和颈饰沿用母版锚点。",style=MaterialTheme.typography.labelSmall)
                        if(a.badge!="none")TextButton(enabled=!saving,onClick={update(a.copy(badge="none"))}){Text("移除当前徽章")}
                        }
                    }
                }
            }
    }
    val footer: @Composable ()->Unit={
            Text(issue?: "试装未写入历史 · 形象库 1,700,000 UTF-8 字节 · 撤销最近64次编辑",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                OutlinedButton(enabled=!saving&&editor.canUndo,onClick={
                    editor.undo();doc=editor.document
                    select(if(doc.appearances.any{it.id==selected})selected else doc.bindings.getValue(role));issue=null
                }){Text("撤销")}
                OutlinedButton(modifier=Modifier.testTag("rest_wardrobe_cancel"),enabled=!saving,onClick=::cancel){Text("取消试装")}
                Button(modifier=Modifier.weight(1f).testTag("rest_wardrobe_save"),enabled=!saving&&nameDraft.isNotBlank()&&nameDraft==a.name&&foreground,onClick={
                    saving=true;issue="正在确认保存…"
                    scope.launch{
                        try{val saved=store.save(editor);onSaved(saved)}
                        catch(e:CancellationException){throw e}
                        catch(e:Exception){issue="保存未确认；草稿仍保留。请刷新核对已有版本，不自动重试。"}
                        finally{saving=false}
                    }
                }){Text(if(saving)"保存中" else "保存形象库")}
            }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=12.dp)){
        val shortWide=maxWidth>maxHeight&&maxWidth>=480.dp
        val previewHeight=(maxHeight*.30f).coerceIn(80.dp,200.dp)
        if(shortWide){
            Row(Modifier.fillMaxSize().semantics{testTagsAsResourceId=true},horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Column(Modifier.weight(1f).fillMaxHeight(),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    roles();binding();preview(Modifier.weight(1f));poses()
                }
                Column(Modifier.weight(1f).fillMaxHeight(),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    tabs();options(Modifier.weight(1f));footer()
                }
            }
        }else{
            Column(Modifier.fillMaxSize().semantics{testTagsAsResourceId=true},verticalArrangement=Arrangement.spacedBy(4.dp)){
                roles();binding();preview(Modifier.height(previewHeight));poses();tabs();options(Modifier.weight(1f));footer()
            }
        }
    }
}

@Composable
private fun WardrobePreview(cache:RestHomeRenderCache,a:Home.Appearance,pose:String,foreground:Boolean,modifier:Modifier,label:String){
    var size by remember{mutableStateOf(IntSize.Zero)}
    var frame by remember{mutableStateOf<android.graphics.Bitmap?>(null)}
    var ready by remember{mutableStateOf<Pair<Home.Appearance,String>?>(null)}
    var failure by remember{mutableStateOf(false)}
    val key=a to pose
    val actualTheme=com.elementeracoast.app.ui.theme.LocalCoastAppearance.current.preset.name
    LaunchedEffect(cache,a,pose,size,foreground){
        if(!foreground||size.width<=0||size.height<=0)return@LaunchedEffect
        failure=false
        try{
            // Coalesce color wheel adjustments; draw the original at actual displayed pixels.
            delay(45)
            val bodySize=cache.preview(a,pose,size.width,size.height)
            frame=bodySize;ready=key
        }catch(e:CancellationException){throw e}
        catch(e:Exception){failure=true}
        catch(e:LinkageError){failure=true}
    }
    Box(modifier.onSizeChanged{size=it}.then(if(label.isNotEmpty())Modifier.semantics{
        contentDescription=label
        stateDescription=when{failure->"error";ready==key->"ready:"+a.bodyId+":"+pose+";palette="+a.palette+";variant="+a.variant.orEmpty()+";glasses="+a.glasses+";neck="+a.neck+";appearance="+a.id+";theme="+actualTheme+";width="+(frame?.width?:0)+";height="+(frame?.height?:0)+";";else->"loading"}
    }else Modifier),contentAlignment=Alignment.Center){
        if(frame!=null&&!failure&&ready==key)Image(requireNotNull(frame).asImageBitmap(),contentDescription=null,modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
        if(failure)Text("母版未能绘制",style=MaterialTheme.typography.labelSmall)
        else if(ready!=key&&label.isNotEmpty())Text("更新预览中",modifier=Modifier.align(Alignment.BottomCenter),style=MaterialTheme.typography.labelSmall)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun WardrobeChoice(title:String,options:List<Pair<String,String>>,selected:String,enabled:Boolean,tag:String?=null,onSelect:(String)->Unit){
    var expanded by remember{mutableStateOf(false)}
    Box{
        OutlinedButton(modifier=Modifier.fillMaxWidth().then(if(tag==null)Modifier else Modifier.testTag(tag)),enabled=enabled,onClick={expanded=true}){
            Text(title+"："+(options.firstOrNull{it.first==selected}?.second?:selected))
        }
        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}){
            for((id,label) in options)DropdownMenuItem(text={Text(label)},modifier=if(tag==null)Modifier else Modifier.testTag(tag+"_choice_"+id).semantics{testTagsAsResourceId=true},onClick={expanded=false;onSelect(id)})
        }
    }
}

@Composable
private fun WardrobeToggle(title:String,checked:Boolean,enabled:Boolean,onChange:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text(title,Modifier.weight(1f));Switch(checked=checked,onCheckedChange=onChange,enabled=enabled)
    }
}

@Composable
private fun WardrobeColorRow(title:String,value:String,open:Boolean,enabled:Boolean,onOpen:()->Unit,onColor:(String)->Unit){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        TextButton(enabled=enabled,onClick=onOpen,modifier=Modifier.weight(1f)){Text(title+" "+value)}
        Box(Modifier.size(26.dp).background(Color(android.graphics.Color.parseColor(value)),MaterialTheme.shapes.small))
    }
    if(open){
        val hsv=remember(value){FloatArray(3).also{android.graphics.Color.colorToHSV(android.graphics.Color.parseColor(value),it)}}
        fun hex(h:Float,s:Float,v:Float)=String.format(java.util.Locale.ROOT,"#%06x",android.graphics.Color.HSVToColor(floatArrayOf(h,s,v)) and 0xffffff)
        val latest by rememberUpdatedState(onColor)
        val brightness by rememberUpdatedState(hsv[2])
        Canvas(Modifier.fillMaxWidth().height(130.dp).pointerInput(enabled){
            if(enabled)detectTapGestures{point->
                val dx=point.x-size.width/2f;val dy=point.y-size.height/2f
                val r=min(size.width,size.height)/2f
                if(r>0)latest(hex(((atan2(dy.toDouble(),dx.toDouble())*180.0/kotlin.math.PI+360.0)%360.0).toFloat(), (hypot(dx.toDouble(),dy.toDouble())/r).toFloat().coerceIn(0f,1f),brightness))
            }
        }){
            val r=min(size.width,size.height)/2f
            val c=center
            drawCircle(Brush.sweepGradient(listOf(Color.Red,Color.Yellow,Color.Green,Color.Cyan,Color.Blue,Color.Magenta,Color.Red),c),r,c)
            drawCircle(Brush.radialGradient(listOf(Color.White,Color.White.copy(alpha=0f)),c,r),r,c)
            val angle=hsv[0]*kotlin.math.PI/180
            val p=Offset(c.x+(kotlin.math.cos(angle)*hsv[1]*r).toFloat(),c.y+(kotlin.math.sin(angle)*hsv[1]*r).toFloat())
            drawCircle(Color.Black,5.dp.toPx(),p,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
        Text("明度",style=MaterialTheme.typography.labelSmall)
        Slider(value=hsv[2],onValueChange={onColor(hex(hsv[0],hsv[1],it))},enabled=enabled)
        var input by remember(value){mutableStateOf(value)}
        OutlinedTextField(value=input,onValueChange={
            if(it.length<=7){input=it;if(Regex("#[0-9a-fA-F]{6}").matches(it))onColor(it.lowercase())}
        },enabled=enabled,singleLine=true,label={Text("十六进制颜色")},modifier=Modifier.fillMaxWidth())
    }
}
