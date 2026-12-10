package com.elementeracoast.app.feature.daily.resthome

import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import com.elementeracoast.app.core.local.FileLocalPersistence
import com.elementeracoast.app.core.local.NativeWorkspace
import com.elementeracoast.app.core.model.RestHomeContract
import java.io.File
import kotlinx.coroutines.runBlocking
import okio.buffer
import kotlin.math.roundToInt
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Runs only on a fresh CI emulator using the ordinary product UI, not a
 * validation activity, preseeded household, test edition, or real account. */
@RunWith(AndroidJUnit4::class)
class RestHomeWardrobeDeviceTest {
    internal class Fixture(private val expectedPackage:String="com.elementeracoast.app"){
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        init{
            require(expectedPackage in setOf("com.elementeracoast.app","com.elementeracoast.app.resthomevalidation"))
            assertEquals(expectedPackage,context.packageName)
            assertTrue(NativeWorkspace.select(context,true))
            NativeWorkspace.initialize(context)
            val automation=inst.uiAutomation
            val info=automation.serviceInfo
            info.flags=info.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo=info
        }
        val art=RestHomeArtwork(context)
        val store=RestHomeHouseholds.production(context,art.catalog)
        val device=UiDevice.getInstance(inst)
        fun await(label:String,description:Boolean=false,seconds:Long=90):UiObject2{
            val end=SystemClock.elapsedRealtime()+seconds*1000
            while(SystemClock.elapsedRealtime()<end){
                val found=device.findObject(if(description)By.desc(label)else By.text(label))
                if(found!=null&&found.visibleBounds.width()>0&&found.visibleBounds.height()>0)return found
                SystemClock.sleep(200)
            }
            diagnostic("missing_control")
            error("control_missing: "+label)
        }
        fun freshRoot():android.view.accessibility.AccessibilityNodeInfo?{
            if(android.os.Build.VERSION.SDK_INT>=34)assertTrue("clear actual accessibility cache",inst.uiAutomation.clearCache())
            return inst.uiAutomation.rootInActiveWindow
        }
        fun stateOf(label:String,node:android.view.accessibility.AccessibilityNodeInfo?):String?{
            if(node==null)return null
            if(node.contentDescription?.toString()==label)return node.stateDescription?.toString()
            for(i in 0 until node.childCount)stateOf(label,node.getChild(i))?.let{return it}
            return null
        }
        fun state(label:String,expected:String){
            val end=SystemClock.elapsedRealtime()+90_000
            while(SystemClock.elapsedRealtime()<end){
                if(stateOf(label,freshRoot())?.contains(expected)==true)return
                SystemClock.sleep(200)
            }
            diagnostic("missing_state")
            error("state_missing: "+label+" "+expected+" actual="+stateOf(label,inst.uiAutomation.rootInActiveWindow))
        }
        fun openHome():Long{
            val launch=requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            val drawer=await("打开侧边栏",true)
            assertTrue("real chat drawer opener enabled",drawer.isEnabled)
            drawer.click()
            val daily=await("海岸日报")
            daily.click()
            return enterHome()
        }
        // Both the ordinary UI and original-pixel acceptance drive the
        // same actual Daily card. Re-entry must retain the list position.
        fun enterHome(scroll:Boolean=true,room:String="living"):Long{
            require(room in setOf("living","study","bedroom"))
            state("海岸日报入口列表","page=home;phase=ready")
            awaitCondition("daily_laid_out"){stateOf("海岸日报入口列表",inst.uiAutomation.rootInActiveWindow)?.contains(";total=7")==true}
            diagnostic("daily_home_before_entry")
            if(scroll)listControl("daily_home_list","海岸日报入口列表",5,
                By.res("daily_rest_home_entry").clickable(true).enabled(true),"休憩箱入口")
            else awaitCondition("retained_daily_card_without_scroll"){
                val card=findNode("daily_rest_home_entry")?:return@awaitCondition false
                val list=findNode("daily_home_list")?:return@awaitCondition false
                val b=android.graphics.Rect().also(card::getBoundsInScreen)
                val area=android.graphics.Rect().also(list::getBoundsInScreen)
                card.isVisibleToUser&&card.isEnabled&&card.isClickable&&b.width()>0&&b.height()>0&&area.contains(b.centerX(),b.centerY())
            }
            // After semantic scrolling the card can still be moving under a
            // touch coordinate. Invoke the real card's advertised click action
            // on a fresh accessibility node, not a cached screen coordinate.
            val card=requireNotNull(findNode("daily_rest_home_entry")){"real daily rest-home card disappeared"}
            val listBounds=requireNotNull(findNode("daily_home_list")).let{
                android.graphics.Rect().also(it::getBoundsInScreen)
            }
            val cardBounds=android.graphics.Rect().also(card::getBoundsInScreen)
            val click=android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
            assertTrue("actual visible enabled daily card",card.isVisibleToUser&&card.isEnabled&&card.isClickable&&
                cardBounds.width()>0&&cardBounds.height()>0&&listBounds.contains(cardBounds.centerX(),cardBounds.centerY()))
            assertTrue("daily card advertises click",card.actionList.any{it.id==click})
            diagnostic("daily_home_actual_click")
            val enteredAt=SystemClock.elapsedRealtime()
            val accepted=card.performAction(click)
            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_navigation","daily_rest_home_entry action="+click+" accepted="+accepted)})
            assertTrue("real daily card click accepted",accepted)
            awaitCondition("daily_pet_destination",90){
                findNode("daily_home_list")==null&&device.hasObject(By.desc("返回海岸日报"))&&
                    device.hasObject(By.res("rest_home_room_living"))&&device.hasObject(By.desc("休憩箱场景 "+room))
            }
            await("返回海岸日报",true)
            tagged("rest_home_room_living")
            await("休憩箱场景 "+room,true)
            diagnostic("daily_pet_destination")
            checkpoint("R60_NATIVE_DAILY_ENTRY_OK")
            return enteredAt
        }

        fun awaitCondition(name:String,seconds:Long=30,condition:()->Boolean){
            val end=SystemClock.elapsedRealtime()+seconds*1000
            while(SystemClock.elapsedRealtime()<end){if(condition())return;SystemClock.sleep(100)}
            diagnostic(name);error("state_missing: "+name)
        }
        fun sceneResult(room:String):String{
            val label="休憩箱场景 "+room
            var result=""
            awaitCondition("scene_terminal_"+room,90){
                result=stateOf(label,inst.uiAutomation.rootInActiveWindow).orEmpty()
                result.contains(";phase=error:")||result.contains(";phase=ready;household=saved")&&result.contains(";furniture=ready")&&result.contains(";modelPresent=true")
            }
            diagnostic("scene_terminal_"+room)
            return result
        }
        fun checkpoint(name:String){
            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_checkpoint",name)})
        }
        // Bounded structural accessibility dump. No message body, editable
        // field content, account data, or screenshot ever goes to CI logs.
        fun diagnostic(reason:String){
            val structural=setOf("衣帽间选项","衣帽间预览","绑定到模型形象","绑定到我的形象","当前已绑定","复制","新建","保存形象库","轨迹记忆","自我画像","自我画像内容","用户画像内容","自我画像 · 你如何认识自己","返回","札记证据 1","结束原文预览","回到原消息")
            val lines=mutableListOf<String>();var visited=0
            fun visit(node:android.view.accessibility.AccessibilityNodeInfo?,depth:Int){
                if(node==null||visited++>=160||depth>14||lines.size>=70)return
                val desc=node.contentDescription?.toString().orEmpty();val label=node.text?.toString().orEmpty()
                val tag=node.viewIdResourceName.orEmpty().substringAfterLast('/')
                val scene=desc in setOf("休憩箱状态","休憩箱场景 living","休憩箱场景 study","休憩箱场景 bedroom","休憩箱画面 living","休憩箱画面 study","休憩箱画面 bedroom","桌宠活动区","桌宠拖动区")
                val roomControl=label in setOf("客厅","书房","卧室","原画载入失败","正在载入原画","当前版本尚未包含未核准的徽章素材；原形象没有被修改。","原画暂时无法绘制；没有省略图层或替换形象。")
                val navigation=tag in setOf("daily_home_list","daily_rest_home_entry")||desc in setOf("海岸日报入口列表","打开侧边栏","返回海岸日报")||label in setOf("海岸日报","休憩箱")
                val known=navigation||scene||roomControl||tag=="chat_timeline"||tag.startsWith("chat_variant_r50-")||tag.startsWith("desktop_pet_")||tag.startsWith("coast_theme_")||tag in setOf("coast_drawer_appearance","coast_drawer_daily")||tag.startsWith("rest_wardrobe_")||tag.startsWith("rest_furniture_")||tag.startsWith("rest_home_")||tag.startsWith("portrait_")||label in structural||desc in structural||label.startsWith("修改记录 · ")
                if(known||node.isScrollable){
                    val r=android.graphics.Rect();node.getBoundsInScreen(r)
                    val state=node.stateDescription?.toString().orEmpty()
                    val safeState=state.takeIf{it.matches(Regex("[a-zA-Z0-9_=;:.,/+-]{0,1600}"))}.orEmpty()
                    lines.add("d="+depth+" id="+tag.take(64)+" cls="+node.className.toString().substringAfterLast('.').take(40)+" label="+(if(label in structural||roomControl||label in setOf("海岸日报","休憩箱"))label else if(label.matches(Regex("修改记录 · [0-9]+")))label else "len:"+label.length)+" desc="+(if(desc in structural||scene||desc in setOf("聊天时间线","海岸日报入口列表","打开侧边栏","返回海岸日报"))desc else "len:"+desc.length)+" bounds="+r.flattenToString()+" visible="+node.isVisibleToUser+" click="+node.isClickable+" enabled="+node.isEnabled+" scroll="+node.isScrollable+" actions="+node.actionList.joinToString(","){it.id.toString()}+" state="+safeState)
                }
                for(i in 0 until node.childCount)visit(node.getChild(i),depth+1)
            }
            visit(inst.uiAutomation.rootInActiveWindow,0)
            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_ui_tree",(reason+" nodes="+visited+" "+lines.joinToString(" | ")).take(8000))})
        }
        fun findNode(tag:String,node:android.view.accessibility.AccessibilityNodeInfo?=freshRoot()):android.view.accessibility.AccessibilityNodeInfo?{
            if(node==null)return null
            if(node.viewIdResourceName?.substringAfterLast('/')==tag)return node
            for(i in 0 until node.childCount)findNode(tag,node.getChild(i))?.let{return it}
            return null
        }
        fun tagged(tag:String,enabled:Boolean=true):UiObject2{
            val end=SystemClock.elapsedRealtime()+10_000
            while(SystemClock.elapsedRealtime()<end){
                freshRoot()
                val query=By.res(tag).clickable(true)
                val node=device.findObjects(if(enabled)query.enabled(true)else query).singleOrNull()
                if(node!=null&&node.visibleBounds.width()>0&&node.visibleBounds.height()>0)return node
                SystemClock.sleep(200)
            }
            diagnostic("missing_tag_"+tag);error("control_missing: "+tag)
        }
        // Drive the production lazy collection via its advertised Android
        // accessibility actions. A successful action is not evidence of a
        // scroll until the actual composed visible range has changed.
        private fun clipped(node:android.view.accessibility.AccessibilityNodeInfo):android.graphics.Rect?{
            val out=android.graphics.Rect().also(node::getBoundsInScreen)
            if(!node.isVisibleToUser||out.isEmpty)return null
            if(!out.intersect(0,0,device.displayWidth,device.displayHeight))return null
            node.window?.let{w->val bounds=android.graphics.Rect().also(w::getBoundsInScreen);if(!out.intersect(bounds))return null}
            var parent=node.parent
            while(parent!=null){
                if(parent.isScrollable){val b=android.graphics.Rect().also(parent::getBoundsInScreen);if(!out.intersect(b))return null}
                parent=parent.parent
            }
            // When the actual keyboard window overlays a control, only a
            // nonempty unobscured visible rectangle is eligible.
            val ime=inst.uiAutomation.windows.singleOrNull{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD}
                ?.let{android.graphics.Rect().also(it::getBoundsInScreen)}
            if(ime!=null&&android.graphics.Rect.intersects(out,ime)){
                if(!out.intersect(0,0,device.displayWidth,ime.top))return null
            }
            return out
        }
        private data class VisibleControl(val node:android.view.accessibility.AccessibilityNodeInfo,val area:android.graphics.Rect,val visible:android.graphics.Rect)
        private fun visibleControl(tag:String,listTag:String?=null):VisibleControl?{
            val root=freshRoot()?:return null
            val node=findNode(tag,root)?:return null
            if(!node.isVisibleToUser||!node.isEnabled)return null
            val visible=clipped(node)?:return null
            val area=if(listTag!=null){
                val list=findNode(listTag,root)?:return null
                val state=list.stateDescription?.toString().orEmpty()
                if(state.contains(";scrolling=true")||state.contains(";moving=true"))return null
                clipped(list)?:return null
            }else android.graphics.Rect(0,0,device.displayWidth,device.displayHeight)
            if(!area.contains(visible))return null
            if(tag.startsWith("rest_wardrobe_badge_")){
                val raw=android.graphics.Rect().also(node::getBoundsInScreen)
                if(!area.contains(raw)||raw!=visible)return null
            }
            return VisibleControl(node,area,visible)
        }
        fun visibleTagged(tag:String,listTag:String):UiObject2?{
            if(visibleControl(tag,listTag)==null)return null
            return try{device.findObjects(By.res(tag)).singleOrNull()}catch(_:androidx.test.uiautomator.StaleObjectException){null}
        }
        fun listControl(listTag:String,desc:String,index:Int,selector:androidx.test.uiautomator.BySelector,label:String,fullyVisible:Boolean=false,actionTag:String?=null):UiObject2{
            fun visible():UiObject2?{
                if(actionTag!=null)return visibleTagged(actionTag,listTag)
                return try{
                    val area=device.findObjects(By.res(listTag)).singleOrNull()?.visibleBounds?:return null
                    if(fullyVisible&&stateOf(desc,inst.uiAutomation.rootInActiveWindow)?.contains(";scrolling=true")==true)return null
                    device.findObjects(selector).singleOrNull{val r=it.visibleBounds;r.width()>0&&r.height()>0&&(if(fullyVisible)area.contains(r) else area.contains(r.centerX(),r.centerY()))}
                }catch(_:androidx.test.uiautomator.StaleObjectException){null}
            }
            fun field(s:String,name:String)=s.substringAfter(";$name=","").substringBefore(';').toIntOrNull()
            fun range():String{
                val state=stateOf(desc,if(fullyVisible)freshRoot() else inst.uiAutomation.rootInActiveWindow).orEmpty()
                return listOf("first","offset","last","total").joinToString(":"){field(state,it)?.toString()?:"?"}
            }
            fun awaitProgress(before:String):Boolean{
                val end=SystemClock.elapsedRealtime()+5_000
                var stableRange:String?=null
                var stableSamples=0
                while(SystemClock.elapsedRealtime()<end){
                    if(fullyVisible){
                        val current=stateOf(desc,freshRoot()).orEmpty()
                        val position=listOf("first","offset","last","total").joinToString(":"){field(current,it)?.toString()?:"?"}
                        if(current.contains(";scrolling=false")&&(position!=before||visible()!=null)){
                            stableSamples=if(stableRange==position)stableSamples+1 else 1
                            stableRange=position
                            if(stableSamples>=3)return true
                        }else{stableRange=null;stableSamples=0}
                    }else if(visible()!=null||range()!=before)return true
                    SystemClock.sleep(75)
                }
                return false
            }
            fun perform(id:Int,args:android.os.Bundle?=null):Boolean{
                val node=findNode(listTag)?:return false
                return node.actionList.any{it.id==id}&&node.performAction(id,args)
            }
            fun report(before:String,after:String,action:Int,accepted:Boolean){
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_scroll","list="+listTag+" action="+action+" accepted="+accepted+" before="+before+" after="+after)})
            }
            if(fullyVisible)awaitCondition("settled_"+listTag){stateOf(desc,inst.uiAutomation.rootInActiveWindow)?.contains(";scrolling=false")==true}
            visible()?.let{return it}
            val seek=android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_TO_POSITION.id
            val seekBefore=range()
            val args=android.os.Bundle().apply{
                putInt(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_ROW_INT,index)
                putInt(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_COLUMN_INT,0)
            }
            if(findNode(listTag)?.actionList?.any{it.id==seek}==true){
                val accepted=perform(seek,args)
                if(accepted)awaitProgress(seekBefore)
                report(seekBefore,range(),seek,accepted)
                visible()?.let{return it}
            }
            val seen=mutableSetOf<String>()
            // Each accepted step must actually advance the visible range.
            // The guard is tied to collection size, not an arbitrary swipe count.
            val total=field(stateOf(desc,inst.uiAutomation.rootInActiveWindow).orEmpty(),"total")?:error("missing list range")
            repeat(total+1){
                visible()?.let{return it}
                if(fullyVisible)awaitCondition("settled_step_"+listTag){stateOf(desc,freshRoot())?.contains(";scrolling=false")==true}
                val state=stateOf(desc,if(fullyVisible)freshRoot() else inst.uiAutomation.rootInActiveWindow).orEmpty()
                val before=range()
                if(!seen.add(before)){diagnostic("repeated_range_"+listTag);error("control_missing: "+label+" state="+state)}
                val backwards=index<(field(state,"first")?:0)
                val directional=if(backwards)android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id
                    else android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id
                val standard=if(backwards)android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    else android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                var progressed=false
                for(action in listOf(standard,directional)){
                    if(findNode(listTag)?.actionList?.any{it.id==action}!=true)continue
                    val accepted=perform(action)
                    progressed=accepted&&awaitProgress(before)
                    report(before,range(),action,accepted)
                    visible()?.let{return it}
                    if(progressed)break
                }
                if(!progressed){
                    diagnostic("semantic_range_stalled_"+listTag)
                    error("control_missing: "+label+" state="+stateOf(desc,inst.uiAutomation.rootInActiveWindow))
                }
            }
            diagnostic("target_absent_"+listTag);error("control_missing: "+label+" state="+stateOf(desc,inst.uiAutomation.rootInActiveWindow))
        }
        fun actualTaggedClick(tag:String,listTag:String?=null){
            var candidate:VisibleControl?=null
            awaitCondition("actionable_"+tag){candidate=visibleControl(tag,listTag);candidate?.node?.isClickable==true}
            val control=requireNotNull(candidate)
            val node=control.node
            val action=android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
            assertTrue(node.actionList.any{it.id==action})
            val accepted=node.performAction(action)
            val raw=android.graphics.Rect().also(node::getBoundsInScreen)
            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_navigation","tag="+tag+" action="+action+" accepted="+accepted+" raw="+raw.flattenToString()+" visible="+control.visible.flattenToString()+" area="+control.area.flattenToString())})
            assertTrue("actual control click "+tag,accepted)
        }
        fun clickListTag(listTag:String,desc:String,index:Int,tag:String,label:String){
            listControl(listTag,desc,index,By.res(tag).enabled(true).clickable(true),label,fullyVisible=true,actionTag=tag)
            actualTaggedClick(tag,listTag)
        }
        fun expanded(tag:String){
            awaitCondition("expanded_"+tag){findNode(tag)?.let{it.refresh()&&it.stateDescription?.toString()=="expanded"}==true}
        }
        fun option(label:String,index:Int,tag:String?=null){
            if(tag==null)listControl("rest_wardrobe_options","衣帽间选项",index,By.text(label),label).click()
            else clickListTag("rest_wardrobe_options","衣帽间选项",index,tag,label)
        }
        fun assertFresh(){
            assertNull("fresh synthetic workspace required; never clear existing data",runBlocking{store.read()})
            assertTrue(com.elementeracoast.app.core.remote.RemoteCacheStore(NativeWorkspace.persistence(context),strictReads=true).conversations().isEmpty())
            assertNull(com.elementeracoast.app.core.local.LocalRestJournal(NativeWorkspace.persistence(context)).archive())
        }
        fun seedHousehold():RestHomeContract.Household=runBlocking{
            store.saveLocal(0,RestHomeContract.initial(art.catalog,art.namedAppearance("wolf","r55-model","Synthetic model"),art.namedAppearance("cat","r55-human","Synthetic human")).copy(humanEnabled=true))
        }
    }


    @Test fun actualPrivateBadgePickerSaveCancelAndScope(){
        with(Fixture()){
            assertFresh()
            val original=seedHousehold()
            val humanId=original.bindings.getValue("human")
            val canonical=runBlocking{store.saveLocal(original.revision,original.copy(appearances=original.appearances.map{if(it.id==humanId)it.copy(badge="gpt")else it}))}
            val privateStore=PrivateBadgeStore.production(context)
            assertTrue(privateStore.read().isEmpty())
            fun png(color:Int):ByteArray{
                val b=android.graphics.Bitmap.createBitmap(96,48,android.graphics.Bitmap.Config.ARGB_8888)
                val c=android.graphics.Canvas(b);c.drawRect(12f,8f,84f,40f,android.graphics.Paint().apply{this.color=color})
                return try{java.io.ByteArrayOutputStream().also{assertTrue(b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))}.toByteArray()}finally{b.recycle()}
            }
            val first=png(0xffdb216f.toInt())
            val replacement=png(0xff159d74.toInt())
            val invalid="not a png".encodeToByteArray()
            val files=mutableListOf<android.net.Uri>()
            val syntheticNames=setOf("R95-synthetic-a.png","R95-synthetic-b.png","R95-invalid.png")
            fun pickerEvidence(message:String){
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_picker",message)})
            }
            fun download(name:String,raw:ByteArray){
                require(name in syntheticNames)
                val values=android.content.ContentValues().apply{
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME,name)
                    put(android.provider.MediaStore.Downloads.MIME_TYPE,"image/png")
                    put(android.provider.MediaStore.Downloads.RELATIVE_PATH,android.os.Environment.DIRECTORY_DOWNLOADS+"/")
                    put(android.provider.MediaStore.Downloads.IS_PENDING,1)
                }
                val uri=requireNotNull(context.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,values))
                files.add(uri)
                requireNotNull(context.contentResolver.openOutputStream(uri)).use{it.write(raw)}
                val resolver=context.contentResolver
                assertEquals("publish synthetic download",1,resolver.update(uri,android.content.ContentValues().apply{put(android.provider.MediaStore.Downloads.IS_PENDING,0)},null,null))
                val columns=arrayOf(android.provider.MediaStore.Downloads.DISPLAY_NAME,android.provider.MediaStore.Downloads.MIME_TYPE,
                    android.provider.MediaStore.Downloads.IS_PENDING,android.provider.MediaStore.Downloads.RELATIVE_PATH,android.provider.MediaStore.Downloads.SIZE)
                requireNotNull(resolver.query(uri,columns,null,null,null)).use{c->
                    assertEquals("one owned synthetic download",1,c.count)
                    assertTrue(c.moveToFirst())
                    val exactName=c.getString(0)==name
                    val mime=c.getString(1)=="image/png"
                    val pending=c.getInt(2)
                    val path=c.getString(3)==android.os.Environment.DIRECTORY_DOWNLOADS+"/"
                    val size=c.getLong(4)
                    pickerEvidence("seed="+name+" authority="+(uri.authority=="media")+" exactName="+exactName+" pngMime="+mime+" pending="+pending+" downloadPath="+path+" bytes="+size)
                    assertTrue("exact synthetic filename and PNG MIME",exactName&&mime)
                    assertEquals("download published",0,pending)
                    assertTrue("public Download directory",path)
                    assertEquals("download size",raw.size.toLong(),size)
                }
                assertArrayEquals("actual seeded download bytes",raw,requireNotNull(resolver.openInputStream(uri)).use{it.readBytes()})
                // Check the public Downloads collection with the same MIME
                // constraint as the picker, without querying unrelated rows.
                requireNotNull(resolver.query(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    arrayOf(android.provider.MediaStore.Downloads.DISPLAY_NAME),
                    android.provider.MediaStore.Downloads.DISPLAY_NAME+"=? AND "+android.provider.MediaStore.Downloads.MIME_TYPE+"=? AND "+android.provider.MediaStore.Downloads.IS_PENDING+"=?",
                    arrayOf(name,"image/png","0"),null)).use{c->
                    pickerEvidence("enumerated="+name+" count="+c.count)
                    assertEquals("synthetic PNG is enumerated in Downloads",1,c.count)
                }
            }
            val pickerPackages=setOf("com.android.documentsui","com.google.android.documentsui")
            fun syntheticLabels(value:CharSequence?):Set<String>{
                val text=value?.toString().orEmpty()
                fun filenameChar(c:Char)=c.isLetterOrDigit()||c in "._-"
                return syntheticNames.filterTo(mutableSetOf()){name->
                    val start=text.indexOf(name)
                    start>=0&&(start==0||!filenameChar(text[start-1]))&&
                        (start+name.length==text.length||!filenameChar(text[start+name.length]))
                }
            }
            // Only allowlisted synthetic filenames and system navigation
            // labels are emitted; all other labels are length-only.
            fun pickerSnapshot(phase:String){
                val root=freshRoot()
                if(root==null||root.packageName?.toString() !in pickerPackages){
                    pickerEvidence("phase="+phase+" documentsui=false");return
                }
                val allowed=syntheticNames+setOf("Downloads","Recent","Images","Open from","Show roots","Hide roots","Show navigation drawer","Close navigation drawer","List view","Grid view","Switch to list view","Switch to grid view","No items","No files","Open","Cancel")
                fun safe(value:CharSequence?):String{
                    val s=value?.toString().orEmpty()
                    val names=syntheticLabels(s)
                    return if(s in allowed)s else "len:"+s.length+(if(names.isEmpty())"" else ";synthetic="+names.sorted().joinToString(","))
                }
                var count=0
                fun visit(node:android.view.accessibility.AccessibilityNodeInfo?,depth:Int){
                    if(node==null||depth>16||count>=110)return
                    count++
                    if(node.packageName?.toString() !in pickerPackages)return
                    val b=android.graphics.Rect().also(node::getBoundsInScreen)
                    val id=node.viewIdResourceName.orEmpty().substringAfterLast('/').take(64)
                    pickerEvidence("phase="+phase+" d="+depth+" id="+id+" class="+node.className.toString().substringAfterLast('.').take(48)+
                        " text="+safe(node.text)+" desc="+safe(node.contentDescription)+" visible="+node.isVisibleToUser+" enabled="+node.isEnabled+
                        " clickable="+node.isClickable+" scroll="+node.isScrollable+" bounds="+b.flattenToString()+" actions="+node.actionList.joinToString(","){it.id.toString()})
                    for(i in 0 until node.childCount)visit(node.getChild(i),depth+1)
                }
                visit(root,0)
                pickerEvidence("phase="+phase+" nodes="+count)
            }
            // The R98 device tree proves the Downloads toolbar and breadcrumb
            // are present, but grid cards expose compound descriptions rather
            // than independent filename text. Use the real system list view,
            // and only choose a uniquely identified row of the directory.
            fun pickerRoot():android.view.accessibility.AccessibilityNodeInfo?=
                freshRoot()?.takeIf{it.packageName?.toString() in pickerPackages}
            fun pickerNodes(node:android.view.accessibility.AccessibilityNodeInfo?):List<android.view.accessibility.AccessibilityNodeInfo>{
                if(node==null||node.packageName?.toString() !in pickerPackages)return emptyList()
                val out=mutableListOf(node)
                for(i in 0 until node.childCount)out.addAll(pickerNodes(node.getChild(i)))
                return out
            }
            fun pickerId(node:android.view.accessibility.AccessibilityNodeInfo)=node.viewIdResourceName.orEmpty().substringAfterLast('/')
            fun pickerBounds(node:android.view.accessibility.AccessibilityNodeInfo):android.graphics.Rect?{
                if(!node.isVisibleToUser||!node.isEnabled)return null
                val b=android.graphics.Rect().also(node::getBoundsInScreen)
                if(b.isEmpty||!android.graphics.Rect(0,0,device.displayWidth,device.displayHeight).contains(b))return null
                return b
            }
            fun pickerControl(root:android.view.accessibility.AccessibilityNodeInfo?,id:String)=
                pickerNodes(root).singleOrNull{pickerId(it)==id&&it.isVisibleToUser}
            fun downloadsReady(root:android.view.accessibility.AccessibilityNodeInfo?):Boolean{
                if(root==null||pickerControl(root,"drawer_roots")!=null)return false
                val toolbar=pickerControl(root,"toolbar")?:return false
                val breadcrumb=pickerControl(root,"horizontal_breadcrumb")?:return false
                return pickerNodes(toolbar).any{it.text?.toString()=="Downloads"&&it.isVisibleToUser}&&
                    pickerNodes(breadcrumb).any{pickerId(it)=="breadcrumb_text"&&it.text?.toString()=="Downloads"&&it.isVisibleToUser}&&
                    pickerControl(root,"dir_list")!=null
            }
            // Derive the touch point from two consecutive fresh, identical
            // control bounds. Do not click a moving or clipped drawer row.
            fun pickerTouch(label:String,seconds:Long,locate:(android.view.accessibility.AccessibilityNodeInfo)->android.view.accessibility.AccessibilityNodeInfo?){
                var previous:android.graphics.Rect?=null
                awaitCondition("picker_touch_"+label,seconds){
                    val root=pickerRoot()
                    val node=root?.let(locate)
                    val bounds=node?.let(::pickerBounds)
                    if(bounds==null){previous=null;false}
                    else if(previous!=bounds){previous=bounds;false}
                    else{
                        assertTrue("actual picker touch "+label,device.click(bounds.centerX(),bounds.centerY()))
                        pickerEvidence("touch="+label+" bounds="+bounds.flattenToString())
                        true
                    }
                }
            }
            fun choose(name:String){
                require(name in syntheticNames)
                option(if(privateStore.read().isEmpty())"导入 PNG" else "替换 PNG",5,"rest_wardrobe_badge_import")
                awaitCondition("actual_system_document_picker",15){device.currentPackageName in pickerPackages&&pickerRoot()!=null}
                pickerSnapshot("opened")
                try{
                    if(!downloadsReady(pickerRoot())){
                        if(pickerControl(pickerRoot(),"drawer_roots")==null){
                            pickerTouch("show_roots",15){root->
                                pickerNodes(pickerControl(root,"toolbar")).singleOrNull{it.contentDescription?.toString() in setOf("Show roots","Show navigation drawer")}
                            }
                        }
                        pickerTouch("downloads_root",20){root->
                            val drawer=pickerControl(root,"drawer_roots")?:return@pickerTouch null
                            val area=pickerBounds(drawer)?:return@pickerTouch null
                            pickerNodes(drawer).singleOrNull{node->
                                pickerId(node)=="title"&&node.text?.toString()=="Downloads"&&pickerBounds(node)?.let{area.contains(it)}==true
                            }
                        }
                    }
                    awaitCondition("actual_downloads_toolbar_breadcrumb",20){downloadsReady(pickerRoot())}
                    pickerEvidence("directory=Downloads toolbar=true breadcrumb=true drawerClosed=true")
                    if(pickerControl(pickerRoot(),"sub_menu_list")!=null){
                        pickerTouch("list_view",15){root->
                            if(downloadsReady(root))pickerControl(root,"sub_menu_list") else null
                        }
                    }
                    awaitCondition("actual_downloads_list_view",20){
                        val root=pickerRoot()
                        downloadsReady(root)&&pickerControl(root,"sub_menu_list")==null&&
                            (pickerControl(root,"sub_menu_grid")!=null||pickerControl(root,"dir_list")?.className?.toString()?.endsWith("ListView")==true)
                    }
                    pickerSnapshot("list_ready")
                    awaitCondition("actual_picker_file",20){
                        val root=pickerRoot()
                        if(!downloadsReady(root))return@awaitCondition false
                        val list=pickerControl(root,"dir_list")?:return@awaitCondition false
                        val rows=(0 until list.childCount).mapNotNull{list.getChild(it)}.filter{row->
                            val labels=pickerNodes(row).flatMap{node->
                                (syntheticLabels(node.text)+syntheticLabels(node.contentDescription)).toList()
                            }.toSet()
                            labels==setOf(name)&&pickerBounds(row)!=null
                        }
                        val row=rows.singleOrNull()?:return@awaitCondition false
                        val click=android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
                        if(!row.refresh()||pickerBounds(row)==null||row.actionList.none{it.id==click})return@awaitCondition false
                        val accepted=row.performAction(click)
                        if(accepted)pickerEvidence("file="+name+" uniqueRow=true action="+click+" accepted=true")
                        accepted
                    }
                    awaitCondition("actual_picker_return",20){device.currentPackageName==context.packageName&&freshRoot()?.packageName?.toString()==context.packageName}
                }catch(e:IllegalStateException){
                    pickerSnapshot("selection_failed")
                    throw e
                }
            }
            fun openWardrobe(){
                await("动物形象").click();await("我的形象").click()
                state("衣帽间预览","ready:cat:idle")
                await("配饰").click()
            }
            fun shot(label:String):IntArray{
                val bounds=android.graphics.Rect(await(label,true).visibleBounds)
                val screen=requireNotNull(inst.uiAutomation.takeScreenshot())
                return try{IntArray(bounds.width()*bounds.height()).also{screen.getPixels(it,0,bounds.width(),bounds.left,bounds.top,bounds.width(),bounds.height())}}finally{screen.recycle()}
            }
            fun slider(tag:String,index:Int,value:Float){
                listControl("rest_wardrobe_options","衣帽间选项",index,By.res(tag).enabled(true),tag,fullyVisible=true,actionTag=tag)
                val node=requireNotNull(findNode(tag,freshRoot()))
                val area=android.graphics.Rect().also(requireNotNull(findNode("rest_wardrobe_options"))::getBoundsInScreen)
                val raw=android.graphics.Rect().also(node::getBoundsInScreen)
                assertTrue("actual slider inside options viewport",area.contains(raw)&&!raw.isEmpty)
                val action=android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id
                assertTrue(node.isVisibleToUser&&node.isEnabled&&node.actionList.any{it.id==action})
                assertTrue(node.performAction(action,android.os.Bundle().apply{
                    putFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,value)
                }))
            }
            try{
                download("R95-synthetic-a.png",first);download("R95-synthetic-b.png",replacement);download("R95-invalid.png",invalid)
                openHome();state("休憩箱画面 living","actors=1")
                val bareRoom=shot("休憩箱画面 living")
                openWardrobe();state("衣帽间预览","privateBadge=false;badgeSize=0;badgeY=0")
                val bare=shot("衣帽间预览")
                choose("R95-synthetic-a.png")
                state("衣帽间预览","privateBadge=true;badgeSize=100;badgeY=0")
                val imported=shot("衣帽间预览")
                assertFalse("actual preview pixels change",bare.contentEquals(imported))
                assertTrue(privateStore.read().isEmpty())
                slider("rest_wardrobe_badge_size",6,160f)
                state("衣帽间预览","privateBadge=true;badgeSize=160;badgeY=0")
                val scaled=shot("衣帽间预览");assertFalse(imported.contentEquals(scaled))
                slider("rest_wardrobe_badge_y",7,-22f)
                state("衣帽间预览","privateBadge=true;badgeSize=160;badgeY=-22")
                val shifted=shot("衣帽间预览");assertFalse(scaled.contentEquals(shifted))
                assertTrue(privateStore.read().isEmpty())
                await("保存形象库").click()
                state("休憩箱画面 living","actors=1")
                val saved=privateStore.read().getValue(humanId)
                assertEquals(160,saved.size);assertEquals(-22,saved.y);assertArrayEquals(first,saved.png.originalBytes())
                assertEquals(canonical,runBlocking{store.read()})
                assertFalse("actual room includes private pixels",bareRoom.contentEquals(shot("休憩箱画面 living")))
                checkpoint("R95_NATIVE_PICKER_PREVIEW_SAVE_OK")
                openHome();state("休憩箱画面 living","actors=1")
                openWardrobe();state("衣帽间预览","privateBadge=true;badgeSize=160;badgeY=-22")
                choose("R95-synthetic-b.png")
                state("衣帽间预览","privateBadge=true;badgeSize=160;badgeY=-22")
                awaitCondition("replacement_preview_pixels"){!shifted.contentEquals(shot("衣帽间预览"))}
                await("取消试装").click();state("休憩箱画面 living","actors=1")
                assertEquals(saved,PrivateBadgeStore.production(context).read().getValue(humanId))
                openWardrobe();state("衣帽间预览","privateBadge=true;badgeSize=160;badgeY=-22")
                choose("R95-invalid.png")
                awaitCondition("invalid_picker_rejected"){device.hasObject(By.textContains("导入失败"))}
                state("衣帽间预览","privateBadge=true;badgeSize=160;badgeY=-22")
                assertEquals(saved,privateStore.read().getValue(humanId))
                await("取消试装").click();state("休憩箱画面 living","actors=1")
                checkpoint("R95_NATIVE_REOPEN_CANCEL_INVALID_OK")

                // The exact bytes stay out of the actual portable archive.
                val zip=File(context.cacheDir,"r95-private-boundary.zip");check(!zip.exists())
                try{
                    val manifest=com.elementeracoast.app.core.local.ArchiveV2Local.export(NativeWorkspace.persistence(context),context.packageName,zip,restCatalog=art.catalog)
                    assertTrue(manifest.records.any{it.module=="appearance"&&it.id=="rest-home-owner"})
                    java.util.zip.ZipFile(zip).use{z->
                        val entries=z.entries()
                        while(entries.hasMoreElements()){
                            val entry=entries.nextElement()
                            assertFalse(entry.name.contains("private-png"))
                            val bytes=z.getInputStream(entry).use{it.readBytes()}
                            assertFalse(bytes.contentEquals(first))
                            assertFalse(bytes.toString(Charsets.ISO_8859_1).contains(android.util.Base64.encodeToString(first,android.util.Base64.NO_WRAP)))
                        }
                    }
                }finally{zip.delete()}
                // Distinct synthetic identity namespaces through the same
                // private storage implementation, including stale handles.
                var identity:String?="r95-synthetic-session-a"
                val a=PrivateBadgeStore.scoped(context){identity}
                a.save(emptyMap(),mapOf(humanId to saved))
                identity="r95-synthetic-session-b"
                val b=PrivateBadgeStore.scoped(context){identity}
                assertTrue(a.read().isEmpty());assertTrue(b.read().isEmpty())
                assertTrue(runCatching{a.save(emptyMap(),mapOf(humanId to saved))}.isFailure)
                identity="r95-synthetic-session-a"
                assertEquals(saved,PrivateBadgeStore.scoped(context){identity}.read().getValue(humanId))
                a.save(mapOf(humanId to saved),emptyMap())
                assertEquals(saved,privateStore.read().getValue(humanId))
                assertTrue(runCatching{PrivateBadgePng.decode(first.copyOf(first.size-1))}.isFailure)
                assertTrue(runCatching{PrivateBadgePng.decode("<svg/>".encodeToByteArray())}.isFailure)
                assertTrue(runCatching{PrivateBadgePng.read(ByteArray(PrivateBadgePng.MAX_BYTES+1).inputStream())}.isFailure)
                checkpoint("R95_NATIVE_PRIVATE_SCOPE_EXPORT_OK")

                // Actual native renderer follows the authored slot, keeps
                // transparent original bytes and does not expose SVG images.
                val fresh=RestHomeArtwork(context)
                val actor=canonical.appearances.single{it.id==humanId}
                val cache=RestHomeRenderCache(fresh)
                try{
                    val no=runBlocking{cache.preview(actor,"idle",320,270,privateBadge=null)}
                    val yes=runBlocking{cache.preview(actor,"idle",320,270)}
                    assertFalse(no.sameAs(yes))
                    val bare=runBlocking{cache.preview(actor,"cheer",320,270,"book",125,privateBadge=null)}
                    val held=runBlocking{cache.preview(actor,"cheer",320,270,"book",125)}
                    assertFalse(bare.sameAs(held))
                    assertTrue(runCatching{NativeRaster.draw("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1\" height=\"1\"><image href=\"https://invalid.example/a.png\"/></svg>","whole",1,1)}.isFailure)
                    assertTrue(runCatching{NativeRaster.draw("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1\" height=\"1\"><image href=\"data:image/png;base64,AAAA\"/></svg>","whole",1,1)}.isFailure)
                }finally{cache.close()}
                openWardrobe();state("衣帽间预览","privateBadge=true;badgeSize=160;badgeY=-22")
                option("移除私人徽章",5,"rest_wardrobe_badge_remove")
                state("衣帽间预览","privateBadge=false;badgeSize=0;badgeY=0")
                await("保存形象库").click();state("休憩箱画面 living","actors=1")
                assertTrue(PrivateBadgeStore.production(context).read().isEmpty())
                assertEquals(canonical,runBlocking{store.read()})
                openHome();state("休憩箱画面 living","actors=1")
                openWardrobe();state("衣帽间预览","privateBadge=false;badgeSize=0;badgeY=0")
                checkpoint("R95_NATIVE_REMOVE_REOPEN_OK")
            }finally{files.forEach{context.contentResolver.delete(it,null,null)}}
        }
    }

    @Test fun actualWardrobeSaveReopenCancel(){
        with(Fixture()){
            assertFresh()
            openHome()
            state("休憩箱状态","household=empty")
            await("动物形象").click()
            state("衣帽间预览","ready:wolf:idle")
            fun bindState():Map<String,String>{
                val raw=findNode("rest_wardrobe_bind",freshRoot())?.stateDescription?.toString().orEmpty()
                return raw.split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
            }
            val originalId=requireNotNull(bindState()["appearance"])
            assertEquals(originalId,bindState()["binding"])
            option("复制",1,"rest_wardrobe_copy")
            state("衣帽间选项","panel=body;selected=unbound;role=model;count=3")
            var copied=""
            awaitCondition("actual_new_copy_selected"){
                val root=freshRoot()
                val node=findNode("rest_wardrobe_bind",root)?:return@awaitCondition false
                val fields=node.stateDescription?.toString().orEmpty().split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
                copied=fields["appearance"].orEmpty()
                copied.isNotBlank()&&copied!=originalId&&fields["binding"]==originalId&&node.isEnabled&&node.isClickable&&
                    stateOf("衣帽间预览",root)?.contains(";appearance="+copied+";")==true
            }
            actualTaggedClick("rest_wardrobe_bind")
            state("衣帽间选项","selected=bound;role=model;count=3")
            awaitCondition("actual_copy_binding"){val b=bindState();b["appearance"]==copied&&b["binding"]==copied}
            checkpoint("R69_NATIVE_COPY_ID_BIND_PREVIEW_OK")
            checkpoint("R56_NATIVE_WARDROBE_BIND_CLICK_OK")
            state("衣帽间预览","palette=default")
            await("配色").click()
            state("衣帽间选项","panel=palette;selected=bound")
            option("预设配色：原色",4,"rest_wardrobe_palette_preset")
            val gold=tagged("rest_wardrobe_palette_preset_choice_gold")
            assertTrue(gold.text=="金色"||gold.findObject(By.text("金色"))!=null)
            actualTaggedClick("rest_wardrobe_palette_preset_choice_gold")
            state("衣帽间预览","palette=gold")
            checkpoint("R56_NATIVE_WARDROBE_PALETTE_CLICK_OK")
            await("配饰").click()
            state("衣帽间选项","panel=accessory;selected=bound")
            option("眼镜：无",6,"rest_wardrobe_glasses")
            val glasses=tagged("rest_wardrobe_glasses_choice_round")
            assertTrue(glasses.text=="圆框"||glasses.findObject(By.text("圆框"))!=null)
            actualTaggedClick("rest_wardrobe_glasses_choice_round")
            state("衣帽间预览","glasses=round")
            checkpoint("R56_NATIVE_WARDROBE_ACCESSORY_CLICK_OK")
            await("保存形象库").click()
            state("休憩箱状态","household=saved")
            state("休憩箱画面 living","actors=0")
            val saved=runBlocking{requireNotNull(store.read())}
            assertEquals(1,saved.revision)
            assertEquals(3,saved.appearances.size)
            assertEquals(1,saved.appearances.count{it.name.endsWith(" 副本")})
            val current=saved.appearances.single{it.id==saved.bindings.getValue("model")}
            assertEquals(copied,current.id)
            assertEquals("gold",current.palette)
            assertEquals("round",current.glasses)
            assertTrue(current.name.endsWith(" 副本"))
            assertNotEquals(saved.bindings.getValue("human"),saved.bindings.getValue("model"))
            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_checkpoint","R54_NATIVE_WARDROBE_BOUND_SAVED_OK")})
            // Recreate the activity and construct a fresh disk store, then read
            // via the actual page. No fabricated successful save or UI fixture.
            openHome()
            state("休憩箱状态","household=saved")
            state("休憩箱画面 living","actors=0")
            val fresh=FileLocalPersistence(File(context.noBackupFilesDir,"coast-local-v1"))
            assertEquals(saved,RestHomeContract.decode(art.catalog,fresh.get(RestHomeHouseholds.KEY)))
            await("动物形象").click()
            state("衣帽间预览","palette=gold")
            state("衣帽间预览","glasses=round")
            state("衣帽间预览",";appearance="+copied+";")
            state("衣帽间选项","selected=bound;role=model;count=3")
            assertEquals(saved,runBlocking{store.read()})
            option("新建",1,"rest_wardrobe_new")
            await("取消试装").click()
            state("休憩箱状态","household=saved")
            assertEquals(saved,runBlocking{store.read()})
            assertEquals(saved,RestHomeContract.decode(art.catalog,fresh.get(RestHomeHouseholds.KEY)))
            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_checkpoint","R54_NATIVE_WARDROBE_REOPEN_CANCEL_OK")})
        }
    }
    @Test fun actualIndependentReopenCancel(){
        with(Fixture()){
            assertFresh()
            val saved=seedHousehold()
            openHome()
            state("休憩箱状态","household=saved")
            await("动物形象").click()
            state("衣帽间预览","ready:wolf:idle")
            option("新建",1,"rest_wardrobe_new")
            state("衣帽间选项","selected=unbound;role=model;count=3")
            await("取消试装").click()
            state("休憩箱状态","household=saved")
            openHome()
            state("休憩箱状态","household=saved")
            assertEquals(saved,runBlocking{store.read()})
            val fresh=FileLocalPersistence(File(context.noBackupFilesDir,"coast-local-v1"))
            assertEquals(saved,RestHomeContract.decode(art.catalog,fresh.get(RestHomeHouseholds.KEY)))
            checkpoint("R55_NATIVE_INDEPENDENT_REOPEN_CANCEL_OK")
        }
    }
    @Test fun actualIndependentLiveAnchorThreeRooms(){
        with(Fixture()){
            assertFresh()
            val saved=seedHousehold()
            val persistence=NativeWorkspace.persistence(context)
            val cache=com.elementeracoast.app.core.remote.RemoteCacheStore(persistence,strictReads=true)
            val cid="r50-synthetic-source";val model="local:fixture/model"
            assertTrue(cache.conversations().none{it.id==cid})
            cache.putConversations(cache.conversations()+com.elementeracoast.app.core.remote.RemoteConversation(cid,"R50 Synthetic source"))
            val cfg=com.elementeracoast.app.core.model.ConversationContextSettings(localModelToolsEnabled=true,localModelWriteEnabled=true)
            val entry=com.elementeracoast.app.core.remote.RemoteTurn("r50-entry",user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("r50-user-entry","R50 exact original message"),com.elementeracoast.app.core.remote.RemoteVariant("r50-user-other","R50 alternate message"))))
            val base=com.elementeracoast.app.core.remote.RemoteHistory(conversationId=cid,contextSettings=cfg,turns=listOf(entry))
            cache.putHistory(cid,base)
            val journal=com.elementeracoast.app.core.local.LocalRestJournal(persistence,art.loaded)
            assertNull(journal.archive())
            journal.saveSettings(0,com.elementeracoast.app.core.local.LocalRestJournal.Settings(rest_enabled=true))
            fun session(tid:String)=requireNotNull(com.elementeracoast.app.core.local.LocalToolSession.open(persistence,cid,tid,com.elementeracoast.app.core.remote.RemoteCrossWindowRequest("off"),com.elementeracoast.app.core.remote.RemoteDeskSlip(contextBudget=com.elementeracoast.app.core.remote.RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=art.loaded))
            val entered=session(entry.id).execute("r50-enter","rest_home_write_note","""{"kind":"enter","body":"R50 exact source note","reason":"fixture","emotion":"calm","energy":"low"}""")
            assertTrue(entered.output,entered.ok)
            val turn=com.elementeracoast.app.core.remote.RemoteTurn("r50-action",user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("r50-action-user","R50 fixture action"))))
            val history=base.copy(turns=listOf(entry.copy(user=entry.user.copy(active=1)),turn))
            cache.putHistory(cid,history)
            val action=session(turn.id).execute("r50-anchor","rest_home_anchor","""{"action":"use","room":"bedroom","layout_revision":0,"instance_id":"bedroom:bedroom-bed","anchor_id":"sleep-right"}""")
            assertTrue(action.output,action.ok)
            val anchorBefore=journal.settings()["model_anchor"]
            assertTrue(anchorBefore is kotlinx.serialization.json.JsonObject)
            openHome()
            state("休憩箱画面 living","actors=1")
            state("休憩箱画面 living","human=")
            await("书房").click()
            state("休憩箱画面 study","actors=1")
            state("休憩箱画面 study","human=")
            await("卧室").click()
            state("休憩箱画面 bedroom","actors=2")
            state("休憩箱画面 bedroom","model=bedroom:bedroom-bed/sleep-right")
            state("休憩箱画面 bedroom","human=bedroom:bedroom-bed/sleep-left")
            assertEquals(saved,runBlocking{store.read()})
            assertEquals(history.turns,requireNotNull(cache.history(cid)).turns)
            assertEquals(anchorBefore,journal.settings()["model_anchor"])
            checkpoint("R54_NATIVE_LIVE_ANCHOR_THREE_ROOMS_OK")
        }
    }
    @Test fun actualIndependentFrozenAnchorAndExcerptPreview(){
        with(Fixture()){
            // Only synthetic fixture data, created through the real canonical
            // stores. This test does NOT stand in for actual wardrobe clicks.
            val persistence=NativeWorkspace.persistence(context)
            val existing=com.elementeracoast.app.core.remote.RemoteCacheStore(persistence,strictReads=true)
            assertTrue("fresh independent synthetic emulator required",existing.conversations().isEmpty())
            assertNull(runBlocking{store.read()})
            assertNull(com.elementeracoast.app.core.local.LocalRestJournal(persistence).archive())
            val source=com.elementeracoast.app.core.local.MemoryLocalPersistence()
            val catalog=art.catalog
            val wardrobe=RestHomeHouseholds(catalog,source,null)
            val household=runBlocking{wardrobe.saveLocal(0,RestHomeContract.initial(catalog,
                art.namedAppearance("wolf","r54-model","Synthetic model"),
                art.namedAppearance("cat","r54-human","Synthetic human")).copy(humanEnabled=true))}
            val cache=com.elementeracoast.app.core.remote.RemoteCacheStore(source,strictReads=true)
            val cid="r50-synthetic-source";val model="local:fixture/model"
            assertTrue(cache.conversations().none{it.id==cid})
            cache.putConversations(cache.conversations()+com.elementeracoast.app.core.remote.RemoteConversation(cid,"R50 Synthetic source"))
            val cfg=com.elementeracoast.app.core.model.ConversationContextSettings(localModelToolsEnabled=true,localModelWriteEnabled=true)
            val entry=com.elementeracoast.app.core.remote.RemoteTurn("r50-entry",user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("r50-user-entry","R50 exact original message"),com.elementeracoast.app.core.remote.RemoteVariant("r50-user-other","R50 alternate message"))))
            val base=com.elementeracoast.app.core.remote.RemoteHistory(conversationId=cid,contextSettings=cfg,turns=listOf(entry))
            cache.putHistory(cid,base)
            val journal=com.elementeracoast.app.core.local.LocalRestJournal(source,art.loaded)
            assertNull(journal.archive())
            journal.saveSettings(0,com.elementeracoast.app.core.local.LocalRestJournal.Settings(rest_enabled=true,excerpt_enabled=true,excerpt_min=1))
            fun session(tid:String)=requireNotNull(com.elementeracoast.app.core.local.LocalToolSession.open(source,cid,tid,com.elementeracoast.app.core.remote.RemoteCrossWindowRequest("off"),com.elementeracoast.app.core.remote.RemoteDeskSlip(contextBudget=com.elementeracoast.app.core.remote.RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=art.loaded))
            val entered=session(entry.id).execute("r50-enter","rest_home_write_note","""{"kind":"enter","body":"R50 exact source note","reason":"fixture","emotion":"calm","energy":"low"}""")
            assertTrue(entered.output,entered.ok)
            val turn=com.elementeracoast.app.core.remote.RemoteTurn("r50-action",user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("r50-action-user","R50 fixture action"))))
            val history=base.copy(turns=listOf(entry.copy(user=entry.user.copy(active=1)),turn))
            cache.putHistory(cid,history)
            val action=session(turn.id).execute("r50-anchor","rest_home_anchor","""{"action":"use","room":"bedroom","layout_revision":0,"instance_id":"bedroom:bedroom-bed","anchor_id":"sleep-right"}""")
            assertTrue(action.output,action.ok)
    
            val evidence=journal.archive()!!.getValue("notes").let{(it as kotlinx.serialization.json.JsonArray).first() as kotlinx.serialization.json.JsonObject}.getValue("id").let{(it as kotlinx.serialization.json.JsonPrimitive).content}
            val grant=requireNotNull(journal.prepare(cid,turn.id,model,true,true))
            val portrait=com.elementeracoast.app.core.local.LocalPortraitStore(source)
            val candidate=portrait.submitSelf("R54 synthetic portrait","rewrite","fixture",cid,turn.id,model,1,"candidate",com.elementeracoast.app.core.local.LocalPortraitStore.grant(null),evidenceNoteIds=journal.validateEvidence(listOf(evidence),grant))
            assertEquals("pending",candidate.status)
            portrait.confirm("self_portrait",candidate.id,com.elementeracoast.app.core.remote.RemoteGlobalExcerptConfirmRequest("confirm",null,"user"))
            val dir=java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(),"r54-device-archive").toFile()
            try{
                val app=context.packageName;val zip=File(dir,"fixture.zip")
                val manifest=com.elementeracoast.app.core.local.ArchiveV2Local.export(source,app,zip,restCatalog=catalog)
                val stage=com.elementeracoast.app.core.local.ArchiveV2Stage(dir,"stage")
                assertEquals(manifest,com.elementeracoast.app.core.local.ArchiveV2ZipReader.stage(zip,stage))
                val selection=setOf("chat","appearance","rest_journal","self_portrait")
                com.elementeracoast.app.core.local.ArchiveV2Local.restore(manifest,stage,selection,app,persistence,false,restCatalog=catalog)
                assertNull(runBlocking{store.read()});assertTrue(existing.conversations().isEmpty())
                com.elementeracoast.app.core.local.ArchiveV2Local.restore(manifest,stage,selection,app,persistence,true,restCatalog=catalog)
                assertEquals(household,runBlocking{store.read()})
                val restoredPortrait=requireNotNull(com.elementeracoast.app.core.local.LocalPortraitStore(persistence).read("self_portrait"))
                assertEquals("R54 synthetic portrait",(restoredPortrait.root.getValue("body") as kotlinx.serialization.json.JsonPrimitive).content)
                assertEquals(1,restoredPortrait.revisions.size)
                val restoredEvidence=kotlinx.serialization.json.Json.parseToJsonElement((restoredPortrait.revisions.single().getValue("evidence_note_ids_json") as kotlinx.serialization.json.JsonPrimitive).content)
                assertEquals(kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(evidence))),restoredEvidence)
            }finally{dir.deleteRecursively()}
            val restored=com.elementeracoast.app.core.local.LocalRestJournal(persistence,art.loaded)
            assertEquals(kotlinx.serialization.json.JsonNull,restored.settings()["model_anchor"])
            val restoredRevision=(restored.settings().getValue("revision") as kotlinx.serialization.json.JsonPrimitive).content.toInt()
            restored.saveSettings(restoredRevision,com.elementeracoast.app.core.local.LocalRestJournal.Settings(rest_enabled=true))
            assertEquals(kotlinx.serialization.json.JsonNull,restored.settings()["model_anchor"])
            openHome()
            state("休憩箱画面 living","actors=2")
            await("书房").click();state("休憩箱画面 study","actors=2")
            await("卧室").click()
            state("休憩箱画面 bedroom","model=bedroom:bedroom-bed/sleep-left")
            state("休憩箱画面 bedroom","human=bedroom:bedroom-bed/sleep-right")
            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_checkpoint","R54_NATIVE_FROZEN_ANCHOR_UI_OK")})
            await("返回海岸日报",true).click()
            await("返回",true).click()
            await("打开侧边栏",true).click()
            await("轨迹 / 记忆").click()
            await("自我画像").click()
            await("自我画像 · 你如何认识自己")
            state("自我画像内容","page=self_portrait;load=ready;revision=2;history=1;evidence=1")
            checkpoint("R55_NATIVE_EXCERPT_LOADED_OK")
            diagnostic("portrait_loaded")
            // No candidates in this confirmed fixture; revision history is
            // the fourth actual lazy collection item. All clicks are visible UI.
            clickListTag("portrait_list","自我画像内容",3,"portrait_history","修改记录")
            expanded("portrait_history")
            checkpoint("R56_NATIVE_PORTRAIT_HISTORY_CLICK_OK")
            clickListTag("portrait_list","自我画像内容",3,"portrait_revision_2","revision 2")
            expanded("portrait_revision_2")
            checkpoint("R56_NATIVE_PORTRAIT_REVISION_CLICK_OK")
            clickListTag("portrait_list","自我画像内容",3,"portrait_evidence_2_1","札记证据 1")
            await("R50 exact source note")
            checkpoint("R56_NATIVE_PORTRAIT_EVIDENCE_OPEN_OK")
            await("回到原消息").click()
            state("聊天时间线","mode=preview;loading=false;target=0")
            val original=listControl("chat_timeline","聊天时间线",0,By.res("chat_variant_r50-user-entry"),"exact original variant")
            assertTrue(original.text=="R50 exact original message"||original.findObject(By.text("R50 exact original message"))!=null)
            diagnostic("excerpt_exact_preview")
            assertEquals(history.turns,requireNotNull(existing.history(cid)).turns)
            checkpoint("R59_NATIVE_EXCERPT_EXACT_PREVIEW_OK")
            await("结束原文预览").click()
            state("聊天时间线","mode=canonical;loading=false;target=0")
            val canonical=listControl("chat_timeline","聊天时间线",0,By.res("chat_variant_r50-user-other"),"exact canonical variant")
            assertTrue(canonical.text=="R50 alternate message"||canonical.findObject(By.text("R50 alternate message"))!=null)
            assertTrue(device.findObjects(By.res("chat_variant_r50-user-entry")).isEmpty())
            assertTrue(device.findObjects(By.text("结束原文预览")).isEmpty())
            assertEquals(history.turns,requireNotNull(existing.history(cid)).turns)
            diagnostic("excerpt_exact_canonical")
            checkpoint("R59_NATIVE_EXCERPT_EXACT_RETURN_OK")
            checkpoint("R55_NATIVE_EXCERPT_PREVIEW_UI_OK")
        }
    }
    @Test fun actualWebBrandedArchiveBoundary()=actualWebDualArchive(true)
    @Test fun actualWebUnbrandedArchiveProductRead()=actualWebDualArchive(false)
    private fun actualWebDualArchive(branded:Boolean){
        with(Fixture()){
            assertFresh()
            val raw=java.util.zip.GZIPInputStream(java.util.Base64.getDecoder().decode(inst.context.assets.open(if(branded)"web-dual.zip.gz.b64" else "web-unbranded.zip.gz.b64").bufferedReader().use{it.readText()}.trim()).inputStream()).use{it.readBytes()}
            assertEquals(if(branded)11196 else 11197,raw.size)
            assertEquals(if(branded)"ff7dc2cab04d35712f42c71a0c5fe9e18d150d5e6ae4404cef16c75a3a017f1b" else "9d05bb507a287fea129adf1191ff0c46dd1c27f581e0e25c633918f47c4be267",java.security.MessageDigest.getInstance("SHA-256").digest(raw).joinToString(""){"%02x".format(it)})
            val dir=java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(),"r57-web-original").toFile()
            val persistence=NativeWorkspace.persistence(context)
            val expected:RestHomeContract.Household
            try{
                val zip=File(dir,"original.zip");zip.writeBytes(raw)
                val stage=com.elementeracoast.app.core.local.ArchiveV2Stage(dir,"stage")
                val manifest=com.elementeracoast.app.core.local.ArchiveV2ZipReader.stage(zip,stage)
                assertEquals("backend",manifest.workspace)
                val row=manifest.records.single{it.module=="appearance"&&it.id=="rest-home-owner"}
                assertEquals(if(branded)"f525dae7dc70899830ec1e393955de46619641f6a3b2fe8b221368463db0c506" else "6246e538ca4f45795eff6732a808c251d989fa09456df636850365d80d6a2901",row.recordObject)
                val desc=manifest.objects.single{it.objectSha256==row.recordObject}
                val envelope=kotlinx.serialization.json.Json.parseToJsonElement(stage.verify(desc,1800000L).readText()) as kotlinx.serialization.json.JsonObject
                expected=RestHomeContract.decode(art.catalog,(envelope.getValue("data") as kotlinx.serialization.json.JsonObject).getValue("household").toString())
                assertTrue(expected.humanEnabled)
                assertEquals(2,expected.appearances.size)
                assertNotEquals(expected.bindings["model"],expected.bindings["human"])
                val model=expected.appearances.single{it.id==expected.bindings["model"]}
                val human=expected.appearances.single{it.id==expected.bindings["human"]}
                assertEquals("penguin",model.bodyId);assertEquals("blue",model.palette);assertEquals("rockhopper",model.variant)
                assertEquals("scarf",model.neck);assertEquals("#b53645",model.neckColor);assertEquals(if(branded)"gpt" else "none",model.badge);if(branded)assertEquals(140.0,model.badgeSize,0.0);assertEquals("none",human.badge)
                assertEquals("cat",human.bodyId);assertEquals("human-default",human.id)
                val selection=setOf("chat","appearance","rest_journal")
                com.elementeracoast.app.core.local.ArchiveV2Local.restore(manifest,stage,selection,context.packageName,persistence,false,restCatalog=art.catalog)
                assertNull(runBlocking{store.read()})
                assertNull(com.elementeracoast.app.core.local.LocalRestJournal(persistence).archive())
                com.elementeracoast.app.core.local.ArchiveV2Local.restore(manifest,stage,selection,context.packageName,persistence,true,restCatalog=art.catalog)
                assertEquals(expected,runBlocking{store.read()})
                checkpoint(if(branded)"R58_NATIVE_WEB_DUAL_IMPORT_OK" else "R59_NATIVE_UNBRANDED_IMPORT_OK")
            }finally{dir.deleteRecursively()}
            val journal=com.elementeracoast.app.core.local.LocalRestJournal(persistence,art.loaded)
            assertEquals(kotlinx.serialization.json.JsonNull,journal.settings()["model_anchor"])
            val revision=(journal.settings().getValue("revision") as kotlinx.serialization.json.JsonPrimitive).content.toInt()
            journal.saveSettings(revision,com.elementeracoast.app.core.local.LocalRestJournal.Settings(rest_enabled=true))
            assertEquals(kotlinx.serialization.json.JsonNull,journal.settings()["model_anchor"])
            val archived=requireNotNull(journal.archive())
            val events=archived.getValue("events") as kotlinx.serialization.json.JsonArray
            val anchor=events.map{it as kotlinx.serialization.json.JsonObject}.single{it["kind"]==kotlinx.serialization.json.JsonPrimitive("anchor")}
            fun field(k:String)=(anchor.getValue(k) as kotlinx.serialization.json.JsonPrimitive).content
            val frozen=(journal.events(field("conversation_id"),field("cycle_id"),field("model")).getValue("items") as kotlinx.serialization.json.JsonArray).map{it as kotlinx.serialization.json.JsonObject}.single{it["id"]==anchor["id"]}
            assertEquals(kotlinx.serialization.json.JsonPrimitive(true),frozen["action_frozen"]);assertEquals(anchor["body"],frozen["body"])
            val history=requireNotNull(com.elementeracoast.app.core.remote.RemoteCacheStore(persistence,strictReads=true).history(field("conversation_id")))
            assertEquals("fixture anchor",history.turns.single{it.id==field("source_turn_id")}.user.variants.single{it.id==field("source_user_id")&&!it.hidden}.content)
            checkpoint(if(branded)"R58_NATIVE_WEB_DUAL_FROZEN_SOURCE_OK" else "R59_NATIVE_UNBRANDED_FROZEN_SOURCE_OK")
            openHome()
            await("卧室").click()
            await("休憩箱场景 bedroom",true)
            state("休憩箱场景 bedroom","room=bedroom")
            checkpoint(if(branded)"R58_NATIVE_WEB_DUAL_ROOM_SELECTED_OK" else "R59_NATIVE_UNBRANDED_ROOM_SELECTED_OK")
            val result=sceneResult("bedroom")
            if(branded){
                // R95 owner choice: preserve the old online badge metadata,
                // but do not draw any packaged brand glyph without a local PNG.
                assertTrue(result,result.contains(";phase=ready;household=saved;humanEnabled=true;modelPresent=true;furniture=ready"))
                state("休憩箱画面 bedroom","actors=2")
                assertEquals(expected,runBlocking{store.read()})
                assertEquals(kotlinx.serialization.json.JsonNull,journal.settings()["model_anchor"])
                assertTrue(PrivateBadgeStore.production(context).read().isEmpty())
                checkpoint("R95_NATIVE_LEGACY_METADATA_WITHOUT_GLYPH_OK")
                return@with
            }
            assertTrue(result,result.contains(";phase=ready;household=saved;humanEnabled=true;modelPresent=true;furniture=ready"))
            checkpoint("R59_NATIVE_UNBRANDED_FRAME_READY_OK")
            state("休憩箱画面 bedroom","actors=2")
            state("休憩箱画面 bedroom","model=bedroom:bedroom-bed/sleep-left")
            state("休憩箱画面 bedroom","human=bedroom:bedroom-bed/sleep-right")
            checkpoint("R59_NATIVE_UNBRANDED_ACTORS_OK")
            val frame=stateOf("休憩箱画面 bedroom",inst.uiAutomation.rootInActiveWindow).orEmpty()
            val metrics=frame.split(';').filter{it.matches(Regex("(layers|actors|hits|misses|elapsedMs)=[0-9]+"))}
            assertTrue(metrics.any{it.startsWith("elapsedMs=")})
            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_frame_metrics","room=bedroom;"+metrics.joinToString(";"))})
            await("动物形象").click()
            state("衣帽间预览","ready:penguin:idle")
            state("衣帽间预览","palette=blue")
            state("衣帽间预览","variant=rockhopper")
            state("衣帽间预览","neck=scarf")
            state("衣帽间选项","selected=bound;role=model;count=2")
            await("我的形象").click()
            state("衣帽间预览","ready:cat:idle")
            state("衣帽间选项","selected=bound;role=human;count=2")
            await("取消试装").click()
            state("休憩箱状态","household=saved")
            assertEquals(expected,runBlocking{store.read()})
            checkpoint("R59_NATIVE_UNBRANDED_ARCHIVE_UI_OK")
        }
    }
    @Test fun actualDesktopPetDragInputLifecycle(){
        with(Fixture()){
            assertFresh()
            val saved=seedHousehold()
            val prefs=context.getSharedPreferences("coast_desktop_pet_v1",android.content.Context.MODE_PRIVATE)
            assertFalse(prefs.getBoolean("enabled",false));assertFalse(prefs.getBoolean("shareInputDuration",false))
            openHome()
            state("休憩箱状态","household=saved")
            await("札记与设置").click()
            await("设置").click()
            tagged("desktop_pet_enable").click()
            awaitCondition("desktop_preference_enabled"){prefs.getBoolean("enabled",false)}
            assertFalse(prefs.getBoolean("shareInputDuration",false))
            await("返回").click()
            await("返回").click()
            await("返回海岸日报",true).click()
            await("返回",true).click()
            val label="桌宠活动区"
            state(label,"mode=pet;actors=2")
            awaitCondition("desktop_foreground_loop"){DesktopPetLifecycleObservation.activeLoops()==1}
            checkpoint("R58_NATIVE_DESKTOP_FOREGROUND_OK")
            val handle=await("桌宠拖动区",true)
            val start=handle.visibleBounds
            val lane=await(label,true).visibleBounds
            assertTrue(lane.contains(start))
            val from=android.graphics.Point(start.centerX(),start.centerY())
            val to=android.graphics.Point((from.x-lane.width()/4).coerceAtLeast(lane.left+start.width()/2),(from.y+12).coerceAtMost(lane.bottom-start.height()/2))
            assertTrue("real drag gesture",device.swipe(arrayOf(from,from,to),120))
            awaitCondition("desktop_real_drag"){val current=stateOf(label,inst.uiAutomation.rootInActiveWindow).orEmpty();current.contains(";held=true")&&!current.contains(";position=1.0;")}
            val moved=await("桌宠拖动区",true).visibleBounds
            assertTrue(lane.contains(moved));assertTrue(moved.centerX()<start.centerX())
            checkpoint("R58_NATIVE_DESKTOP_DRAG_OK")
            val composer=device.findObjects(By.clazz("android.widget.EditText").enabled(true)).singleOrNull()
            assertNotNull("ordinary chat composer is visible",composer)
            requireNotNull(composer).click()
            val keyboard=inst.uiAutomation
            val info=keyboard.serviceInfo
            info.flags=info.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            keyboard.serviceInfo=info
            fun imeBounds():android.graphics.Rect?=keyboard.windows.singleOrNull{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD}?.let{android.graphics.Rect().also(it::getBoundsInScreen)}
            awaitCondition("desktop_ime_visible"){imeBounds()!=null}
            val keyboardBounds=requireNotNull(imeBounds())
            val inputBounds=requireNotNull(device.findObjects(By.clazz("android.widget.EditText").enabled(true)).singleOrNull()).visibleBounds
            val petBounds=await("桌宠拖动区",true).visibleBounds
            assertFalse("desktop pet overlaps input",android.graphics.Rect.intersects(petBounds,inputBounds))
            assertFalse("desktop pet overlaps keyboard",android.graphics.Rect.intersects(petBounds,keyboardBounds))
            checkpoint("R58_NATIVE_DESKTOP_INPUT_AVOIDANCE_OK")
            assertTrue(device.pressKeyCode(android.view.KeyEvent.KEYCODE_A))
            awaitCondition("desktop_actual_input_activity",10){stateOf(label,inst.uiAutomation.rootInActiveWindow)?.contains(";typing=true;")==true&&DesktopPetLifecycleObservation.activeMotions()>0}
            checkpoint("R58_NATIVE_DESKTOP_ACTIVITY_OK")
            assertTrue(device.pressHome())
            awaitCondition("desktop_background_quiet"){DesktopPetLifecycleObservation.activeLoops()==0&&DesktopPetLifecycleObservation.activeMotions()==0}
            checkpoint("R58_NATIVE_DESKTOP_BACKGROUND_OK")
            val launch=requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            state(label,"mode=pet;actors=2")
            awaitCondition("desktop_resumed_quiet"){DesktopPetLifecycleObservation.activeLoops()==1&&stateOf(label,inst.uiAutomation.rootInActiveWindow)?.contains(";typing=false;")==true&&DesktopPetLifecycleObservation.activeMotions()==0}
            assertEquals(saved,runBlocking{store.read()})
            assertFalse(prefs.getBoolean("shareInputDuration",false))
            assertNull(com.elementeracoast.app.core.local.LocalRestJournal(NativeWorkspace.persistence(context)).archive())
            checkpoint("R58_NATIVE_DESKTOP_RESUME_OK")
        }
    }
    @Test fun actualOriginalDensityThreeRoomFrameBaseline(){
        with(Fixture()){
            assertFresh()
            val saved=seedHousehold()
            val persistence=NativeWorkspace.persistence(context)
            val cache=com.elementeracoast.app.core.remote.RemoteCacheStore(persistence,strictReads=true)
            val cid="r60-render-source";val model="local:fixture/model"
            cache.putConversations(listOf(com.elementeracoast.app.core.remote.RemoteConversation(cid,"Synthetic rendering source")))
            val cfg=com.elementeracoast.app.core.model.ConversationContextSettings(localModelToolsEnabled=true,localModelWriteEnabled=true)
            val entry=com.elementeracoast.app.core.remote.RemoteTurn("r60-render-turn",user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("r60-render-user","Synthetic entry"))))
            val history=com.elementeracoast.app.core.remote.RemoteHistory(conversationId=cid,contextSettings=cfg,turns=listOf(entry))
            cache.putHistory(cid,history)
            val journal=com.elementeracoast.app.core.local.LocalRestJournal(persistence,art.loaded)
            journal.saveSettings(0,com.elementeracoast.app.core.local.LocalRestJournal.Settings(rest_enabled=true))
            val session=requireNotNull(com.elementeracoast.app.core.local.LocalToolSession.open(persistence,cid,entry.id,com.elementeracoast.app.core.remote.RemoteCrossWindowRequest("off"),com.elementeracoast.app.core.remote.RemoteDeskSlip(contextBudget=com.elementeracoast.app.core.remote.RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=art.loaded))
            val entered=session.execute("r60-render-enter","rest_home_write_note","""{"kind":"enter","body":"Synthetic render note","reason":"fixture","emotion":"calm","energy":"low"}""")
            assertTrue(entered.output,entered.ok)
            assertEquals(kotlinx.serialization.json.JsonNull,journal.settings()["model_anchor"])
            openHome()
            fun reportRoom(room:String,visit:String){
                val result=sceneResult(room)
                assertTrue(result,result.contains(";phase=ready;household=saved;humanEnabled=true;modelPresent=true;furniture=ready"))
                val label="休憩箱画面 "+room
                state(label,"actors=2")
                val frame=stateOf(label,inst.uiAutomation.rootInActiveWindow).orEmpty()
                val fields=frame.split(';').mapNotNull{v->val i=v.indexOf('=');if(i<0)null else v.substring(0,i) to v.substring(i+1)}.toMap()
                val expectedAnchors=when(room){
                    "living"->"living:living-nest/nest" to "living:living-sofa/seat"
                    "study"->"study:study-chair/seat" to "study:study-cushion/rest"
                    else->"bedroom:bedroom-bed/sleep-left" to "bedroom:bedroom-bed/sleep-right"
                }
                assertEquals(expectedAnchors.first,fields["model"]);assertEquals(expectedAnchors.second,fields["human"])
                val layers=fields.getValue("layers").toInt()
                assertEquals(layers,fields.getValue("hits").toInt()+fields.getValue("misses").toInt())
                val width=fields.getValue("canvasWidth").toInt()
                assertEquals(await(label,true).visibleBounds.width(),width)
                assertTrue(width>0&&fields.getValue("rasterPixels").toLong()>0L)
                assertTrue(fields.getValue("cacheBytes").toLong() in 1..(48L*1024*1024))
                val metrics=fields.filter{it.key in setOf("layers","actors","hits","misses","elapsedMs","canvasWidth","cacheBytes","rasterPixels")}
                assertEquals(8,metrics.size)
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_frame_metrics","room="+room+";visit="+visit+";"+metrics.entries.joinToString(";"){it.key+"="+it.value})})
                val stages=listOf("planUs","sourcePaintUs","queueUs","prepareUs","primitiveUs","serializeUs","jniUs","decodeUs","nativeParseUs","nativeRasterUs","nativeEncodeUs").associateWith{fields.getValue(it).toLong()}
                assertTrue(stages.values.all{it>=0L})
                if(fields.getValue("misses").toInt()==0)assertTrue(stages.filterKeys{it!="planUs"}.values.all{it==0L})
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_render_stages","room="+room+";visit="+visit+";"+stages.entries.joinToString(";"){it.key+"="+it.value})})
            }
            reportRoom("living","first_visit")
            val transitions=listOf("study" to "书房","bedroom" to "卧室","living" to "客厅","study" to "书房","bedroom" to "卧室","living" to "客厅")
            val samples=RestHomeWindowFrameSample(inst)
            try{
                transitions.forEachIndexed{index,(room,label)->
                    await(label).click()
                    reportRoom(room,if(index<2)"first_visit" else "revisit")
                }
            }finally{samples.close()}
            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_window_metrics","scenario=original_density_room_transitions;"+samples.summary())})
            assertEquals(saved,runBlocking{store.read()})
            assertEquals(history.turns,requireNotNull(cache.history(cid)).turns)
            assertEquals(kotlinx.serialization.json.JsonNull,journal.settings()["model_anchor"])
            checkpoint("R60_NATIVE_ORIGINAL_DENSITY_ROOMS_OK")
        }
    }

    @Test fun actualRoomViewResizeNamePersistence(){
        with(Fixture()){
            assertFresh()
            val prefs=context.getSharedPreferences("coast_rest_home_view_local_v1",android.content.Context.MODE_PRIVATE)
            val repo=RestFurnitureRepository.production(context,art.catalog)
            val original=runBlocking{repo.read("living")}
            assertNull(original.layout)
            openHome()
            val scene="休憩箱画面 living";val divider="房间画面分界线"
            state(scene,"actors=0");state(divider,"size=default")
            fun frameBounds(expectedWidth:Int?=null):android.graphics.Rect?{
                val root=freshRoot()?:return null
                fun find(node:android.view.accessibility.AccessibilityNodeInfo?):android.view.accessibility.AccessibilityNodeInfo?{
                    if(node==null)return null
                    if(node.contentDescription?.toString()==scene&&node.isVisibleToUser)return node
                    for(i in 0 until node.childCount)find(node.getChild(i))?.let{return it}
                    return null
                }
                val node=find(root)?:return null
                val b=android.graphics.Rect().also(node::getBoundsInScreen)
                val raw=node.stateDescription?.toString().orEmpty()
                return b.takeIf{it.width()>0&&it.height()>0&&(expectedWidth==null||it.width()==expectedWidth)&&raw.contains(";canvasWidth="+it.width()+";")}
            }
            var before:android.graphics.Rect?=null
            awaitCondition("default_actual_density",90){before=frameBounds();before!=null}
            val beforeRect=requireNotNull(before)
            val handle=await(divider,true).visibleBounds
            assertTrue("real upward divider drag",device.swipe(handle.centerX(),handle.centerY(),handle.centerX(),handle.centerY()-160,30))
            state(divider,"size=small")
            awaitCondition("small_actual_density",90){
                frameBounds()?.width()?.let{it<beforeRect.width()}==true
            }
            val after=requireNotNull(frameBounds())
            val dims=art.catalog.rooms.getValue("living")
            assertTrue("scene aspect preserved",kotlin.math.abs(after.height()-after.width()*dims.height/dims.width)<=2.0)
            assertEquals("small",prefs.getString("scene_size",null))
            checkpoint("R66_NATIVE_ROOM_RESIZE_OK")
            fun snap(down:Boolean,expected:String){
                val b=await(divider,true).visibleBounds
                assertTrue(b.width()>0&&b.height()>0)
                val end=b.centerY()+if(down)160 else -160
                assertTrue("real divider gesture "+expected,end in 0 until device.displayHeight)
                assertTrue(device.swipe(b.centerX(),b.centerY(),b.centerX(),end,30))
                state(divider,"size="+expected)
                assertEquals(expected,prefs.getString("scene_size",null))
                awaitCondition("settled_frame_"+expected,90){frameBounds()!=null}
            }
            snap(true,"default")
            snap(true,"large")
            snap(false,"default")
            snap(false,"small")
            awaitCondition("small_density_restored",90){
                frameBounds(after.width())!=null
            }
            checkpoint("R67_NATIVE_ROOM_ALL_SNAPS_OK")
            await("命名").click()
            awaitCondition("room_name_field"){device.hasObject(By.res("rest_home_room_name"))}
            device.findObject(By.res("rest_home_room_name")).text="Synthetic draft"
            await("取消").click()
            assertEquals(original,runBlocking{repo.read("living")})
            await("命名").click()
            awaitCondition("room_name_field"){device.hasObject(By.res("rest_home_room_name"))}
            device.findObject(By.res("rest_home_room_name")).text="Synthetic room"
            await("保存名称").click()
            state(divider,"size=small")
            awaitCondition("formal_room_name_saved"){runBlocking{repo.read("living").layout?.name}=="Synthetic room"}
            val namedLayout=requireNotNull(runBlocking{repo.read("living").layout})
            assertEquals(1,namedLayout.revision);assertEquals(art.loaded.layouts.getValue("living"),namedLayout.instances)
            assertNull(prefs.getString("name_living",null))
            checkpoint("R66_NATIVE_ROOM_NAME_SAVE_CANCEL_OK")
            openHome()
            val named=tagged("rest_home_room_living")
            assertTrue(named.text=="Synthetic room"||named.findObject(By.text("Synthetic room"))!=null)
            state(divider,"size=small");state(scene,"actors=0")
            awaitCondition("reopened_actual_density",90){frameBounds(after.width())!=null}
            tagged("rest_home_room_study").click()
            state("休憩箱画面 study","actors=0")
            tagged("rest_home_room_living").click()
            state(scene,"actors=0")
            assertEquals(namedLayout,runBlocking{repo.read("living").layout})
            assertNull(runBlocking{repo.read("study").layout})
            assertNull(runBlocking{repo.read("bedroom").layout})
            assertNull(runBlocking{store.read()})
            assertNull(com.elementeracoast.app.core.local.LocalRestJournal(NativeWorkspace.persistence(context)).archive())
            checkpoint("R66_NATIVE_ROOM_VIEW_REOPEN_OK")
        }
    }

    @Test fun actualRoomComposerImeResizeRestore(){
        with(Fixture()){
            assertFresh()
            val saved=seedHousehold()
            val persistence=NativeWorkspace.persistence(context)
            val cache=com.elementeracoast.app.core.remote.RemoteCacheStore(persistence,strictReads=true)
            val cid="r68-room-ime-source";val model="local:fixture/model"
            cache.putConversations(listOf(com.elementeracoast.app.core.remote.RemoteConversation(cid,"Synthetic room IME source")))
            val cfg=com.elementeracoast.app.core.model.ConversationContextSettings(localModelToolsEnabled=true,localModelWriteEnabled=true)
            val entry=com.elementeracoast.app.core.remote.RemoteTurn("r68-ime-turn",user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("r68-ime-user","Synthetic entry"))))
            val history=com.elementeracoast.app.core.remote.RemoteHistory(conversationId=cid,contextSettings=cfg,turns=listOf(entry))
            cache.putHistory(cid,history)
            val journal=com.elementeracoast.app.core.local.LocalRestJournal(persistence,art.loaded)
            journal.saveSettings(0,com.elementeracoast.app.core.local.LocalRestJournal.Settings(rest_enabled=true))
            val session=requireNotNull(com.elementeracoast.app.core.local.LocalToolSession.open(persistence,cid,entry.id,com.elementeracoast.app.core.remote.RemoteCrossWindowRequest("off"),com.elementeracoast.app.core.remote.RemoteDeskSlip(contextBudget=com.elementeracoast.app.core.remote.RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=art.loaded))
            val entered=session.execute("r68-room-ime-enter","rest_home_write_note","""{"kind":"enter","body":"Synthetic room IME","reason":"fixture","emotion":"calm","energy":"low"}""")
            assertTrue(entered.output,entered.ok)
            val beforeJournal=journal.archive()
            openHome()
            val keyboard=inst.uiAutomation
            fun appRoot():android.view.accessibility.AccessibilityNodeInfo?{
                val active=freshRoot()
                if(active?.packageName?.toString()==context.packageName)return active
                return keyboard.windows.filter{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION}
                    .mapNotNull{it.root}.singleOrNull{it.packageName?.toString()==context.packageName}
            }
            fun find(root:android.view.accessibility.AccessibilityNodeInfo?,tag:String):android.view.accessibility.AccessibilityNodeInfo?{
                if(root==null)return null
                if(root.viewIdResourceName?.substringAfterLast('/')==tag)return root
                for(i in 0 until root.childCount)find(root.getChild(i),tag)?.let{return it}
                return null
            }
            fun bounds(n:android.view.accessibility.AccessibilityNodeInfo)=android.graphics.Rect().also(n::getBoundsInScreen)
            fun actualIme()=keyboard.windows.singleOrNull{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD}
                ?.let{android.graphics.Rect().also(it::getBoundsInScreen)}?.takeIf{android.graphics.Rect.intersects(it,android.graphics.Rect(0,0,device.displayWidth,device.displayHeight))}
            fun inset():android.graphics.Rect?{
                val activity=resumedCoastActivity(inst)?:return null
                var rect:android.graphics.Rect?=null
                inst.runOnMainSync{
                    val i=activity.window.decorView.rootWindowInsets
                    if(i!=null&&i.isVisible(android.view.WindowInsets.Type.ime())){
                        val bottom=i.getInsets(android.view.WindowInsets.Type.ime()).bottom
                        val win=activity.windowManager.currentWindowMetrics.bounds
                        if(bottom>0)rect=android.graphics.Rect(win.left,win.bottom-bottom,win.right,win.bottom)
                    }
                }
                return rect
            }
            fun fields()=find(appRoot(),"rest_home_page")?.stateDescription?.toString().orEmpty().split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
            fun readyWidth():Int?{
                val f=fields()
                val w=f["canvasWidth"]?.toIntOrNull()?:return null
                return w.takeIf{it>0&&f["frameWidth"]==w.toString()&&f["size"]=="default"}
            }
            state("休憩箱画面 living","actors=2")
            var initial=0
            awaitCondition("room_ime_original_density",90){initial=readyWidth()?:0;initial>0}
            val initialBounds=await("休憩箱画面 living",true).visibleBounds
            val roomDims=art.catalog.rooms.getValue("living")
            assertEquals(initial,initialBounds.width())
            assertTrue(kotlin.math.abs(initialBounds.height()-initial*roomDims.height/roomDims.width)<=2.0)
            checkpoint("R69_NATIVE_ROOM_IME_INITIAL_FRAME_OK")
            val visited=mutableSetOf<Int>()
            while(true){
                val root=appRoot()
                val page=requireNotNull(find(root,"rest_home_page"))
                val edit=find(root,"rest_home_composer")
                val visible=edit?.let{it.isVisibleToUser&&it.isEnabled&&it.isEditable&&bounds(page).contains(bounds(it).centerX(),bounds(it).centerY())}==true
                if(visible)break
                awaitCondition("room_composer_scroll_settled"){fields()["moving"]=="false"}
                val fresh=requireNotNull(find(appRoot(),"rest_home_page"))
                val snapshot=fresh.stateDescription?.toString().orEmpty().split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
                if(snapshot["moving"]!="false")continue
                val before=requireNotNull(snapshot["scroll"]?.toIntOrNull())
                val max=requireNotNull(snapshot["max"]?.toIntOrNull())
                assertTrue("scroll must make progress",visited.add(before))
                val action=android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                assertTrue("actual room has remaining scroll and advertises forward: "+before+"/"+max,before<max&&fresh.actionList.any{it.id==action})
                val accepted=fresh.performAction(action)
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_scroll","list=rest_home_page action="+action+" accepted="+accepted+" before="+before+" max="+max)})
                assertTrue("actual room scroll accepted",accepted)
                awaitCondition("room_composer_scroll_progress"){val f=fields();f["moving"]=="false"&&f["scroll"]?.toIntOrNull()?.let{it!=before}==true}
            }
            val field=requireNotNull(find(appRoot(),"rest_home_composer"))
            assertTrue(field.isVisibleToUser&&field.isEditable)
            val b=bounds(field);assertTrue(b.width()>0&&b.height()>0)
            assertTrue(device.click(b.centerX(),b.centerY()))
            awaitCondition("room_real_ime_visible"){actualIme()!=null&&inset()!=null&&find(appRoot(),"rest_home_composer")?.isFocused==true}
            awaitCondition("room_ime_actual_density_shrinks",90){readyWidth()?.let{it<initial}==true}
            var geometry=""
            // Await the actual relocation/scroll settling after resize, not
            // a fixed sleep or a clipped rectangle that hides overlap.
            try{awaitCondition("room_ime_relocated"){
                val key=actualIme()?:return@awaitCondition false
                val reserved=inset()?:return@awaitCondition false
                val root=appRoot()
                val page=find(root,"rest_home_page")?:return@awaitCondition false
                val focused=find(root,"rest_home_composer")?:return@awaitCondition false
                val input=bounds(focused)
                geometry="ime="+key.flattenToString()+";inset="+reserved.flattenToString()+";input="+input.flattenToString()+";page="+bounds(page).flattenToString()+";"+page.stateDescription
                val settled=page.stateDescription?.toString()?.contains(";moving=false")==true
                settled&&focused.isEditable&&focused.isFocused&&focused.isVisibleToUser&&input.width()>0&&input.height()>0&&
                    !android.graphics.Rect.intersects(input,key)&&!android.graphics.Rect.intersects(input,reserved)
            }}catch(e:IllegalStateException){
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_ime_geometry","reason=room_composer_relocation_failed;"+geometry)})
                throw e
            }
            val key=requireNotNull(actualIme());val reserved=requireNotNull(inset())
            val focused=requireNotNull(find(appRoot(),"rest_home_composer"))
            val input=bounds(focused)
            val smaller=requireNotNull(readyWidth())
            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_ime_geometry","reason=room_composer_relocated;"+geometry+";canvasBefore="+initial+";canvasDuring="+smaller)})
            assertTrue(focused.isEditable&&focused.isFocused&&focused.isVisibleToUser&&input.width()>0&&input.height()>0)
            assertFalse(android.graphics.Rect.intersects(input,key));assertFalse(android.graphics.Rect.intersects(input,reserved))
            assertTrue(device.pressKeyCode(android.view.KeyEvent.KEYCODE_A))
            awaitCondition("room_real_input"){find(appRoot(),"rest_home_composer")?.text?.toString()?.lowercase()=="a"}
            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_ime_geometry","reason=room_composer;ime="+key.flattenToString()+";inset="+reserved.flattenToString()+";input="+input.flattenToString()+";canvasBefore="+initial+";canvasDuring="+smaller)})
            assertTrue(device.pressBack())
            awaitCondition("room_actual_ime_closed"){actualIme()==null&&inset()==null}
            awaitCondition("room_ime_original_density_restored",90){readyWidth()==initial}
            // The restored taller scene can move the editor below the fold.
            // Inspect the unchanged text through actual page scrolling.
            val restoredOffsets=mutableSetOf<Int>()
            while(find(appRoot(),"rest_home_composer")?.isVisibleToUser!=true){
                val page=requireNotNull(find(appRoot(),"rest_home_page"))
                val f=page.stateDescription?.toString().orEmpty().split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
                if(f["moving"]!="false"){awaitCondition("room_restored_scroll_settled"){fields()["moving"]=="false"};continue}
                val before=requireNotNull(f["scroll"]?.toIntOrNull())
                val max=requireNotNull(f["max"]?.toIntOrNull())
                val action=android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                assertTrue("restored page scroll progress",before<max&&restoredOffsets.add(before)&&page.actionList.any{it.id==action})
                assertTrue(page.performAction(action))
                awaitCondition("room_restored_composer_visible"){val next=fields();next["moving"]=="false"&&next["scroll"]?.toIntOrNull()?.let{it!=before}==true}
            }
            assertEquals("a",find(appRoot(),"rest_home_composer")?.text?.toString()?.lowercase())
            assertNull(actualIme());assertNull(inset())
            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_ime_geometry","reason=room_composer_restored;"+fields().entries.joinToString(";"){it.key+"="+it.value})})
            val prefs=context.getSharedPreferences("coast_rest_home_view_local_v1",android.content.Context.MODE_PRIVATE)
            assertEquals("default",prefs.getString("scene_size","default"))
            assertEquals(saved,runBlocking{store.read()})
            assertEquals(history.turns,requireNotNull(cache.history(cid)).turns)
            assertEquals(beforeJournal,journal.archive())
            checkpoint("R68_NATIVE_ROOM_REAL_IME_RESTORE_OK")
        }
    }

    @Test fun actualJournalFourSwitchMatrix(){
        with(Fixture()){
            assertFresh()
            val persistence=NativeWorkspace.persistence(context)
            val repo=RestJournalRepository.production(context)
            val journal=com.elementeracoast.app.core.local.LocalRestJournal(persistence,art.loaded)
            val cache=com.elementeracoast.app.core.remote.RemoteCacheStore(persistence,strictReads=true)
            val cid="r72-matrix";val model="local:fixture/model"
            cache.putConversations(listOf(com.elementeracoast.app.core.remote.RemoteConversation(cid,"Synthetic journal matrix")))
            val cfg=com.elementeracoast.app.core.model.ConversationContextSettings(localModelToolsEnabled=true,localModelWriteEnabled=true)
            var history=com.elementeracoast.app.core.remote.RemoteHistory(conversationId=cid,contextSettings=cfg)
            cache.putHistory(cid,history)
            fun readSettings()=runBlocking{repo.state()}
            fun save(v:com.elementeracoast.app.core.local.LocalRestJournal.Settings){
                val previous=readSettings()
                val rev=previous.getValue("revision").jsonPrimitive.content.toInt()
                val result=runBlocking{repo.save(rev,v)}
                assertEquals(rev+1,result.getValue("revision").jsonPrimitive.content.toInt())
                assertEquals(result,readSettings())
                assertEquals(v,com.elementeracoast.app.core.local.LocalRestJournal.json.decodeFromJsonElement(com.elementeracoast.app.core.local.LocalRestJournal.Settings.serializer(),result.getValue("settings")))
                assertTrue(runCatching{runBlocking{repo.save(rev,v)}}.isFailure)
                assertEquals(result,readSettings())
            }
            fun begin(id:String):com.elementeracoast.app.core.local.LocalToolSession{
                val t=com.elementeracoast.app.core.remote.RemoteTurn(id,user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("u-"+id,"Synthetic "+id))))
                history=history.copy(turns=history.turns+t);cache.putHistory(cid,history)
                return requireNotNull(com.elementeracoast.app.core.local.LocalToolSession.open(persistence,cid,id,com.elementeracoast.app.core.remote.RemoteCrossWindowRequest("off"),com.elementeracoast.app.core.remote.RemoteDeskSlip(contextBudget=com.elementeracoast.app.core.remote.RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=art.loaded))
            }
            fun finish(id:String){
                history=history.copy(turns=history.turns.map{t->if(t.id==id)t.copy(assistant=com.elementeracoast.app.core.remote.RemoteAssistantBranches(variantsByUserVariant=mapOf("0" to listOf(com.elementeracoast.app.core.remote.RemoteVariant("a-"+id,"Synthetic reply",modelId=model,finishReason="stop",generationSource="chat")))))else t})
                cache.putHistory(cid,history);persistence.readConsistent{com.elementeracoast.app.core.local.LocalRestJournal(it,art.loaded).observe(cid,history)}
            }
            fun write(s:com.elementeracoast.app.core.local.LocalToolSession,id:String,body:String)=s.execute(id,"rest_home_write_note",body)
            fun notes(query:String)=journal.notes(kotlinx.serialization.json.buildJsonObject{
                put("query",kotlinx.serialization.json.JsonPrimitive(query));put("limit",kotlinx.serialization.json.JsonPrimitive(20))
            }).getValue("items").jsonArray.map{it.jsonObject}
            fun bodies(rows:List<kotlinx.serialization.json.JsonObject>)=rows.map{it.getValue("body").jsonPrimitive.content}.toSet()
            val all=com.elementeracoast.app.core.local.LocalRestJournal.Settings(rest_enabled=true,excerpt_enabled=true,excerpt_min=1)
            save(all)
            begin("warm");finish("warm")
            val o=write(begin("seed-ordinary"),"seed-o","""{"kind":"ordinary","body":"r72-seed ordinary"}""");assertTrue(o.output,o.ok);finish("seed-ordinary")
            begin("gap");finish("gap")
            val e=write(begin("seed-enter"),"seed-e","""{"kind":"enter","body":"r72-seed dual","ordinary":true,"reason":"fixture","emotion":"calm","energy":"low"}""");assertTrue(e.output,e.ok);finish("seed-enter")
            val x=write(begin("seed-extra"),"seed-x","""{"kind":"extra","body":"r72-seed rest"}""");assertTrue(x.output,x.ok);finish("seed-extra")
            val active=readSettings().getValue("active_cycle")
            val seedRows=notes("r72-seed")
            assertEquals(3,seedRows.size)
            val allBodies=setOf("r72-seed ordinary","r72-seed dual","r72-seed rest")
            assertEquals(allBodies,bodies(seedRows))
            for(mask in 0..15){
                val v=all.copy(rest_enabled=mask and 1!=0,excerpt_enabled=mask and 2!=0,rest_history=mask and 4!=0,excerpt_history=mask and 8!=0)
                save(v)
                assertEquals(active,readSettings().getValue("active_cycle"))
                val readRest=v.rest_enabled||v.rest_history;val readOrdinary=v.excerpt_enabled||v.excerpt_history
                val warm="m-"+mask+"-warm";begin(warm);finish(warm)
                val id="m-"+mask;val session=begin(id)
                val specs=session.tools.toString()
                assertEquals(v.rest_enabled||v.excerpt_enabled,specs.contains("rest_home_write_note"))
                assertEquals(readRest||readOrdinary,specs.contains("rest_home_read_notes"))
                val read=session.execute("read-"+mask,"rest_home_read_notes","""{"query":"r72-seed","limit":20}""")
                assertEquals(readRest||readOrdinary,read.ok)
                val expected=seedRows.filter{(readOrdinary||it.getValue("ordinary").jsonPrimitive.content=="0")&&(readRest||it.getValue("kind").jsonPrimitive.content=="ordinary")}
                if(read.ok){
                    val result=kotlinx.serialization.json.Json.parseToJsonElement(read.output).jsonObject.getValue("items").jsonArray.map{it.jsonObject}
                    assertEquals(bodies(expected),bodies(result))
                    assertEquals(expected.map{it.getValue("id")}.toSet(),result.map{it.getValue("id")}.toSet())
                }
                val oldCount=notes("r72-probe").size
                val ordinaryWrite=write(session,"ordinary-"+mask,"""{"kind":"ordinary","body":"r72-probe ordinary $mask"}""")
                val extraWrite=write(session,"extra-"+mask,"""{"kind":"extra","body":"r72-probe extra $mask"}""")
                assertEquals(ordinaryWrite.output,v.excerpt_enabled,ordinaryWrite.ok)
                assertEquals(extraWrite.output,v.rest_enabled,extraWrite.ok)
                assertEquals(oldCount+(if(v.excerpt_enabled)1 else 0)+(if(v.rest_enabled)1 else 0),notes("r72-probe").size)
                finish(id)
                val ledger=requireNotNull(journal.archive()).getValue("turns").jsonArray.map{it.jsonObject}.singleOrNull{it.getValue("turn_id").jsonPrimitive.content==id}
                if(!v.rest_enabled&&!v.excerpt_enabled)assertNull(ledger)else{
                    val row=requireNotNull(ledger)
                    assertEquals(if(v.rest_enabled)"1"else"0",row.getValue("rest").jsonPrimitive.content)
                    assertEquals(if(v.excerpt_enabled)"1"else"0",row.getValue("ordinary").jsonPrimitive.content)
                }
                assertEquals(active,readSettings().getValue("active_cycle"))
                assertEquals(allBodies,bodies(notes("r72-seed")))
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_matrix","mask="+mask+";read="+expected.size+";ordinary="+ordinaryWrite.ok+";rest="+extraWrite.ok)})
            }
            val stale=begin("stale")
            val before=journal.archive()!!.getValue("notes")
            save(all.copy(rest_enabled=false,excerpt_enabled=false,rest_history=false,excerpt_history=false))
            assertFalse(stale.execute("stale-read","rest_home_read_notes","{}").ok)
            assertFalse(write(stale,"stale-write","""{"kind":"extra","body":"stale"}""").ok)
            assertEquals(before,journal.archive()!!.getValue("notes"))
            assertEquals(active,readSettings().getValue("active_cycle"))
            save(all)
            val resumed=begin("resume")
            assertTrue(resumed.execute("resumed-read","rest_home_read_notes","""{"query":"r72-seed","limit":20}""").ok)
            assertEquals(active,readSettings().getValue("active_cycle"))
            checkpoint("R72_NATIVE_JOURNAL_SWITCH_MATRIX_OK")
        }
    }

    @Test fun actualFurnitureColorAssociationUndoSaveCancel(){
        with(Fixture()){
            assertFresh()
            val repo=RestFurnitureRepository.production(context,art.catalog)
            val room="living"
            val extras=listOf("extras/afternoon.json","extras/stationery.json").flatMap{path->
                art.document(path).getValue("assets").jsonArray.map{it.jsonObject}
            }
            assertEquals(14,extras.size)
            for(a in extras){
                val path=a.getValue("file").jsonPrimitive.content
                val bytes=art.source(path).encodeToByteArray()
                val digest=java.security.MessageDigest.getInstance("SHA-1")
                digest.update("blob ${bytes.size}\u0000".encodeToByteArray())
                assertEquals(a.getValue("sourceBlob").jsonPrimitive.content,digest.digest(bytes).joinToString(""){"%02x".format(it)})
            }
            checkpoint("R70_NATIVE_EXTRA_MASTER_BYTES_OK")
            val item=RestHomeContract.Instance("r66-furniture","extra-laptop",art.catalog.version,180.0,240.0,.5)
            val records=com.elementeracoast.app.core.local.LocalSideRecords(NativeWorkspace.persistence(context))
            fun makeBook(title:String)=records.importBook(kotlinx.serialization.json.buildJsonObject{
                put("title",kotlinx.serialization.json.JsonPrimitive(title));put("format",kotlinx.serialization.json.JsonPrimitive("txt"))
                put("chapters",kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.buildJsonObject{
                    put("title",kotlinx.serialization.json.JsonPrimitive("One"));put("body",kotlinx.serialization.json.JsonPrimitive("Synthetic original text"))
                })))
            }).getValue("id").let{(it as kotlinx.serialization.json.JsonPrimitive).content}
            val book=makeBook("R68 exact furniture book")
            val other=makeBook("R68 other book")
            assertNotEquals(book,other)
            // Actual persistent baseline, with an approved master that has
            // an explicitly declared color slot. All edits below are real UI.
            val baseline=runBlocking{repo.save(0,com.elementeracoast.app.core.model.RestFurniture.Layout(room,1,art.loaded.layouts.getValue(room)+item))}
            assertEquals(1,baseline.revision)
            openHome()
            state("休憩箱场景 living",";furniture=ready")
            await("布置房间").click()
            val label="家具编辑选项";val listTag="rest_furniture_options"
            fun position():Pair<Int,Int>?{
                val raw=findNode(listTag,freshRoot())?.stateDescription?.toString()?:return null
                val fields=raw.split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
                if(fields["moving"]!="false")return null
                return (fields["scroll"]?.toIntOrNull()?:return null) to (fields["max"]?.toIntOrNull()?:return null)
            }
            fun visible(tag:String):UiObject2?=visibleTagged(tag,listTag)
            fun seek(tag:String):UiObject2{
                awaitCondition("furniture_scroll_ready"){position()!=null}
                visible(tag)?.let{return it}
                val visited=mutableSetOf<Pair<Boolean,Int>>()
                var forward=false
                while(true){
                    val (offset,max)=requireNotNull(position())
                    if(!forward&&offset==0)forward=true
                    if(forward&&offset==max){visible(tag)?.let{return it};break}
                    check(visited.add(forward to offset)){"furniture scroll repeated: "+tag}
                    val area=device.findObject(By.res(listTag)).visibleBounds
                    val action=if(forward)android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    val root=inst.uiAutomation.rootInActiveWindow
                    fun find(node:android.view.accessibility.AccessibilityNodeInfo?):android.view.accessibility.AccessibilityNodeInfo?{
                        if(node==null)return null
                        if(node.viewIdResourceName?.substringAfterLast('/')==listTag)return node
                        for(i in 0 until node.childCount)find(node.getChild(i))?.let{return it}
                        return null
                    }
                    val node=requireNotNull(find(root))
                    assertTrue(area.width()>0&&area.height()>0&&node.refresh()&&node.actionList.any{it.id==action}&&node.performAction(action))
                    awaitCondition("furniture_scroll_progress"){position()?.first?.let{it!=offset}==true}
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_scroll","list="+listTag+" action="+action+" accepted=true before="+offset+" after="+position()?.first)})
                    visible(tag)?.let{return it}
                }
                diagnostic("furniture_option_missing");error("control_missing: "+tag)
            }
            val canvasTag="rest_furniture_canvas"
            var actualCanvas:android.graphics.Rect?=null
            awaitCondition("furniture_actual_canvas"){
                val node=findNode(canvasTag,freshRoot())?:return@awaitCondition false
                val b=android.graphics.Rect().also(node::getBoundsInScreen)
                val fields=node.stateDescription?.toString().orEmpty()
                if(fields.contains(";phase=error;")){diagnostic("furniture_render_error");error("actual furniture render failed: "+fields)}
                actualCanvas=b.takeIf{node.isVisibleToUser&&it.width()>0&&it.height()>0&&fields.startsWith("ready=true;width="+it.width()+";phase=ready;layers=")&&
                    fields.substringAfter(";layers=").substringBefore(';').toIntOrNull()?.let{count->count>0}==true}
                actualCanvas!=null
            }
            val canvas=requireNotNull(actualCanvas)
            val plan=art.plan(room,null,layout=baseline.instances)
            assertTrue(plan.layers.any{it.id==item.id&&it.assetId=="extra-laptop"})
            val actualState=findNode(canvasTag,freshRoot())?.stateDescription?.toString().orEmpty()
            assertTrue(actualState.contains(";layers="+plan.layers.size+";"))
            checkpoint("R70_NATIVE_FURNITURE_ORIGINAL_FRAME_OK")
            val dims=art.catalog.rooms.getValue(room)
            val asset=art.catalog.furniture.getValue(item.assetId)
            val x=(canvas.left+(item.x+asset.width*item.scale/2)*canvas.width()/dims.width).toInt()
            val y=(canvas.top+(item.y+asset.height*item.scale/2)*canvas.height()/dims.height).toInt()
            assertTrue(canvas.contains(x,y)&&canvas.contains(x+64,y+32))
            assertTrue("actual long-press furniture drag",device.drag(x,y,x+64,y+32,30))
            fun draftField(key:String)=findNode(listTag,freshRoot())?.stateDescription?.toString().orEmpty().substringAfter(";"+key+"=","").substringBefore(';')
            awaitCondition("actual_furniture_drag"){draftField("selected")==item.id&&draftField("x").toDoubleOrNull()?.let{it>item.x}==true&&draftField("y").toDoubleOrNull()?.let{it>item.y}==true}
            assertTrue(kotlin.math.abs(draftField("x").toDouble()-(item.x+64*dims.width/canvas.width()))<=2.0)
            assertTrue(kotlin.math.abs(draftField("y").toDouble()-(item.y+32*dims.height/canvas.height()))<=2.0)
            assertEquals(baseline,runBlocking{repo.read(room).layout})
            actualTaggedClick("rest_furniture_undo")
            awaitCondition("actual_furniture_drag_undo"){draftField("x").toDoubleOrNull()==item.x&&draftField("y").toDoubleOrNull()==item.y}
            val firstTag="rest_furniture_order_"+item.id
            val nextId=baseline.instances[baseline.instances.lastIndex-1].id
            val secondTag="rest_furniture_order_"+nextId
            seek(firstTag)
            var handlePair:Pair<android.graphics.Rect,android.graphics.Rect>?=null
            fun fullOrderPair():Pair<android.graphics.Rect,android.graphics.Rect>?{
                val root=freshRoot()
                val list=findNode(listTag,root)?:return null
                if(list.stateDescription?.toString()?.contains(";moving=false")!=true)return null
                val first=findNode(firstTag,root)?:return null
                val second=findNode(secondTag,root)?:return null
                val area=android.graphics.Rect().also(list::getBoundsInScreen)
                val a=android.graphics.Rect().also(first::getBoundsInScreen)
                val b=android.graphics.Rect().also(second::getBoundsInScreen)
                return (a to b).takeIf{first.isVisibleToUser&&second.isVisibleToUser&&area.contains(a)&&area.contains(b)&&a.height()==b.height()&&a.height()>0&&b.centerY()-a.centerY()==a.height()}
            }
            handlePair=fullOrderPair()
            if(handlePair==null){
                val root=freshRoot()
                val list=requireNotNull(findNode(listTag,root))
                val first=requireNotNull(findNode(firstTag,root))
                val area=android.graphics.Rect().also(list::getBoundsInScreen)
                val top=android.graphics.Rect().also(first::getBoundsInScreen)
                val before=requireNotNull(list.stateDescription?.toString()?.substringAfter("scroll=")?.substringBefore(';')?.toIntOrNull())
                // The outer page advertises scrolling, but a page-sized
                // action would scroll BOTH target rows off screen. Start
                // above the nested order list, travel a real row height
                // plus device touch slop (the old 10px gesture never moved).
                val slop=android.view.ViewConfiguration.get(context).scaledTouchSlop
                val action=android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                assertTrue("outer list advertises actual forward scroll",list.isScrollable&&list.actionList.any{it.id==action})
                val rowHeight=top.height()
                val deficit=(top.bottom+rowHeight-area.bottom).coerceAtLeast(0)
                val distance=maxOf(rowHeight+slop,deficit+2*slop)
                val start=top.top-maxOf(1,slop/2)
                val end=start-distance
                assertTrue("actual outer gesture remains within its viewport",area.contains(area.centerX(),start)&&area.contains(area.centerX(),end))
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_scroll","list="+listTag+" action="+action+" gesture=outer_swipe before="+before+" slop="+slop+" distance="+distance+" deficit="+deficit)})
                assertTrue(device.swipe(area.centerX(),start,area.centerX(),end,100))
                awaitCondition("order_parent_scroll"){position()?.first?.let{it>before}==true}
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_scroll","list="+listTag+" gesture=outer_swipe accepted=true before="+before+" after="+position()?.first)})
                awaitCondition("both_order_handles_visible"){handlePair=fullOrderPair();handlePair!=null}
            }
            val (handle,next)=requireNotNull(handlePair)
            assertTrue(handle.height()>0&&next.height()>0&&next.centerY()>handle.centerY())
            assertTrue("actual long-press order drag",device.drag(handle.centerX(),handle.centerY(),next.centerX(),next.centerY(),30))
            val reordered=baseline.instances.toMutableList().apply{add(lastIndex-1,removeAt(lastIndex))}
            awaitCondition("actual_furniture_order"){draftField("order")==reordered.joinToString(","){it.id}}
            assertEquals(baseline,runBlocking{repo.read(room).layout})
            actualTaggedClick("rest_furniture_undo")
            awaitCondition("actual_furniture_order_undo"){draftField("order")==baseline.instances.joinToString(","){it.id}}
            checkpoint("R68_NATIVE_FURNITURE_DRAG_ORDER_OK")
            val colorTag="rest_furniture_color_primary"
            val applyTag="rest_furniture_apply_primary"
            fun color(value:String){
                seek(colorTag).text=value
                assertEquals(value,seek(colorTag).text)
                // Dismiss real IME before scrolling the remaining controls;
                // do not use the keyboard extract editor as the list target.
                if(inst.uiAutomation.windows.any{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD}){
                    assertTrue(device.pressBack())
                    awaitCondition("furniture_keyboard_closed"){inst.uiAutomation.windows.none{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD}}
                }
                seek(applyTag);actualTaggedClick(applyTag,listTag)
            }
            assertEquals("#e1ceb0",seek(colorTag).text)
            color("#345678")
            assertEquals(baseline,runBlocking{repo.read(room).layout})
            tagged("rest_furniture_undo");actualTaggedClick("rest_furniture_undo")
            awaitCondition("actual_furniture_undo"){seek(colorTag).text=="#e1ceb0"}
            assertEquals(baseline,runBlocking{repo.read(room).layout})
            checkpoint("R66_NATIVE_FURNITURE_UNDO_OK")
            color("#345678")
            seek("rest_furniture_association_diary");actualTaggedClick("rest_furniture_association_diary",listTag)
            tagged("rest_furniture_save");actualTaggedClick("rest_furniture_save")
            awaitCondition("actual_furniture_saved"){runBlocking{repo.read(room).revision==2}}
            val saved=requireNotNull(runBlocking{repo.read(room).layout})
            assertEquals(baseline.instances.dropLast(1)+item.copy(colors=mapOf("primary" to "#345678"),association="diary"),saved.instances)
            state("休憩箱场景 living",";furniture=ready")
            checkpoint("R66_NATIVE_FURNITURE_COLOR_ASSOCIATION_SAVE_OK")
            await("布置房间").click()
            assertEquals("#345678",seek(colorTag).text)
            val diary=seek("rest_furniture_association_diary")
            assertTrue("persisted association visibly selected",diary.isChecked||diary.isSelected)
            seek("rest_furniture_association_chat");actualTaggedClick("rest_furniture_association_chat",listTag)
            tagged("rest_furniture_cancel");actualTaggedClick("rest_furniture_cancel")
            state("休憩箱场景 living",";furniture=ready")
            assertEquals(saved,runBlocking{repo.read(room).layout})
            assertNull(runBlocking{store.read()})
            assertNull(com.elementeracoast.app.core.local.LocalRestJournal(NativeWorkspace.persistence(context)).archive())
            checkpoint("R66_NATIVE_FURNITURE_REOPEN_CANCEL_OK")
            await("布置房间").click()
            seek("rest_furniture_association_library");actualTaggedClick("rest_furniture_association_library",listTag)
            // Scroll to the real picker via its stable tag, choose the exact
            // synthetic book rather than accepting the shelf as a return.
            seek("rest_furniture_target_picker");actualTaggedClick("rest_furniture_target_picker",listTag)
            await("R68 exact furniture book").click()
            actualTaggedClick("rest_furniture_save")
            awaitCondition("actual_furniture_target_saved"){runBlocking{repo.read(room).layout?.instances?.singleOrNull{it.id==item.id}?.targetId}==book}
            val linked=requireNotNull(runBlocking{repo.read(room).layout})
            assertEquals(saved.copy(revision=3,instances=saved.instances.map{if(it.id==item.id)it.copy(association="library",targetId=book)else it}),linked)
            state("休憩箱画面 living","actors=0")
            val real=await("休憩箱画面 living",true).visibleBounds
            val tx=(real.left+(item.x+asset.width*item.scale/2)*real.width()/dims.width).toInt()
            val ty=(real.top+(item.y+asset.height*item.scale/2)*real.height()/dims.height).toInt()
            assertTrue(real.contains(tx,ty)&&device.click(tx,ty))
            await("打开 书房").click()
            await("R68 exact furniture book")
            assertFalse(device.hasObject(By.text("R68 other book")))
            await("返回",true).click()
            state("休憩箱画面 living","actors=0")
            assertEquals(linked,runBlocking{repo.read(room).layout})
            assertNull(com.elementeracoast.app.core.local.LocalRestJournal(NativeWorkspace.persistence(context)).archive())
            checkpoint("R68_NATIVE_FURNITURE_EXACT_SOURCE_RETURN_OK")
        }
    }

    @Test fun actualExtraFurnitureRasterCoverage(){
        with(Fixture()){
            assertFresh()
            val room="living"
            val dims=art.catalog.rooms.getValue(room)
            val extras=listOf("extras/afternoon.json","extras/stationery.json").flatMap{path->
                art.document(path).getValue("assets").jsonArray.map{it.jsonObject}
            }
            assertEquals(14,extras.size)
            val density=720.0/dims.width
            val seen=mutableSetOf<String>()
            var colored=0
            fun nonEmpty(bitmap:android.graphics.Bitmap){
                val pixels=IntArray(bitmap.width*bitmap.height)
                bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
                assertTrue("actual nonempty raster",pixels.any{(it ushr 24)!=0})
            }
            for(a in extras){
                val id=a.getValue("id").jsonPrimitive.content
                assertTrue(seen.add(id))
                val asset=art.catalog.furniture.getValue(id)
                val instance=RestHomeContract.Instance("r71-"+id,id,art.catalog.version,100.0,100.0,.5)
                val original=art.plan(room,null,layout=listOf(instance)).layers.filter{it.assetId==id}
                assertTrue("actual approved layer "+id,original.isNotEmpty())
                val colors=asset.colorSlots.keys.associateWith{"#345678"}
                val variant=if(colors.isEmpty())emptyList() else art.plan(room,null,layout=listOf(instance.copy(colors=colors))).layers.filter{it.assetId==id}
                if(colors.isNotEmpty())assertEquals(original.map{it.part},variant.map{it.part})
                var changed=false
                for((index,layer) in original.withIndex()){
                    val w=(layer.width*density).roundToInt().coerceAtLeast(1)
                    val h=(layer.height*density).roundToInt().coerceAtLeast(1)
                    val base=NativeRaster.draw(art.paint(layer),layer.part,w,h)
                    try{
                        assertEquals(w,base.width);assertEquals(h,base.height);nonEmpty(base)
                        if(variant.isNotEmpty()){
                            val tinted=NativeRaster.draw(art.paint(variant[index]),layer.part,w,h)
                            try{
                                assertEquals(w,tinted.width);assertEquals(h,tinted.height);nonEmpty(tinted)
                                if(!base.sameAs(tinted))changed=true
                            }finally{tinted.recycle()}
                        }
                    }finally{base.recycle()}
                }
                if(colors.isNotEmpty()){
                    assertTrue("declared color slots alter actual pixels: "+id,changed)
                    colored++
                }
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_extra_raster","id="+id+" layers="+original.size+" colorSlots="+colors.size+" changed="+changed)})
            }
            assertEquals(14,seen.size)
            assertTrue(colored>0)
            assertNull(runBlocking{store.read()})
            assertNull(com.elementeracoast.app.core.local.LocalRestJournal(NativeWorkspace.persistence(context)).archive())
            checkpoint("R71_NATIVE_EXTRA_RASTER_MATRIX_OK")
        }
    }

    @Test fun actualHeldFlower(){
        with(Fixture()){
            assertFresh()
            val saved=seedHousehold()
            val persistence=NativeWorkspace.persistence(context)
            val cache=com.elementeracoast.app.core.remote.RemoteCacheStore(persistence,strictReads=true)
            val cid="r76-flower-source";val model="local:fixture/model"
            // Fresh emulator only: configure the canonical local catalog and profile.
            // The reserved example endpoint is never contacted by this interaction test.
            val providers=com.elementeracoast.app.core.local.LocalProviderStore(context)
            assertTrue(providers.load().isEmpty())
            providers.upsert(com.elementeracoast.app.core.local.LocalProviderConfig("fixture","Synthetic model","https://example.com/v1","offline-fixture-only",listOf("model")))
            cache.putProfile(com.elementeracoast.app.core.remote.RemoteProfile(currentChatModel=model))
            assertEquals(model,cache.profile()?.currentChatModel)
            assertNotNull(providers.resolve(model))
            cache.putConversations(listOf(com.elementeracoast.app.core.remote.RemoteConversation(cid,"Synthetic flower source")))
            val cfg=com.elementeracoast.app.core.model.ConversationContextSettings(localModelToolsEnabled=true,localModelWriteEnabled=true)
            val entry=com.elementeracoast.app.core.remote.RemoteTurn("r76-flower-turn",user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("r76-flower-user","Synthetic entry"))))
            cache.putHistory(cid,com.elementeracoast.app.core.remote.RemoteHistory(conversationId=cid,contextSettings=cfg,turns=listOf(entry)))
            val journal=com.elementeracoast.app.core.local.LocalRestJournal(persistence,art.loaded)
            journal.saveSettings(0,com.elementeracoast.app.core.local.LocalRestJournal.Settings(rest_enabled=true))
            val session=requireNotNull(com.elementeracoast.app.core.local.LocalToolSession.open(persistence,cid,entry.id,com.elementeracoast.app.core.remote.RemoteCrossWindowRequest("off"),com.elementeracoast.app.core.remote.RemoteDeskSlip(contextBudget=com.elementeracoast.app.core.remote.RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=art.loaded))
            val entered=session.execute("r76-flower-enter","rest_home_write_note","""{"kind":"enter","body":"Synthetic flower","reason":"fixture","emotion":"calm","energy":"low"}""")
            assertTrue(entered.output,entered.ok)
            val cycle=journal.settings().getValue("active_cycle").jsonObject.getValue("id").jsonPrimitive.content
            // Select the actual source conversation in the ordinary drawer before
            // entering Daily. A seeded cycle alone does not select a source.
            val launch=requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            await("打开侧边栏",true).click()
            await("Synthetic flower source").click()
            await("打开侧边栏",true).click()
            await("海岸日报").click()
            enterHome()
            val label="休憩箱画面 living"
            state(label,"actors=2")
            state(label,"heldFlower=none")
            fun picture():Pair<android.graphics.Rect,android.graphics.Bitmap>{
                val bounds=android.graphics.Rect(await(label,true).visibleBounds)
                val screen=requireNotNull(inst.uiAutomation.takeScreenshot())
                try{return bounds to android.graphics.Bitmap.createBitmap(screen,bounds.left,bounds.top,bounds.width(),bounds.height()).copy(android.graphics.Bitmap.Config.ARGB_8888,false)}
                finally{screen.recycle()}
            }
            val (originalBounds,original)=picture()
            try{
                val tag="rest_home_gift_flower"
                val page="rest_home_page"
                val visited=mutableSetOf<String>()
                while(visibleTagged(tag,page)==null){
                    awaitCondition("gift_room_scroll_settled"){findNode(page)?.stateDescription?.toString()?.contains(";moving=false")==true}
                    val node=requireNotNull(findNode(page))
                    val fields=node.stateDescription?.toString().orEmpty().split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
                    if(fields["moving"]!="false")continue
                    val before=requireNotNull(fields["scroll"]?.toIntOrNull())
                    val max=requireNotNull(fields["max"]?.toIntOrNull())
                    val action=android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    val available=node.actionList.any{it.id==action}
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_scroll","gift page before="+before+" max="+max+" advertised="+available)})
                    if(before>=max||!available){diagnostic("gift_control_missing_at_scroll_boundary");error("control_missing: "+tag+" before="+before+" max="+max)}
                    assertTrue("gift scroll progress",visited.add(before.toString()))
                    val accepted=node.performAction(action)
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_scroll","gift action="+action+" accepted="+accepted+" before="+before)})
                    assertTrue("actual room forward action",accepted)
                    awaitCondition("gift_scroll_progress"){val s=findNode(page)?.stateDescription?.toString().orEmpty();s.contains(";moving=false")&&s.substringAfter(";scroll=").substringBefore(";").toIntOrNull()?.let{it!=before}==true}
                }
                actualTaggedClick(tag,page)
                state(label,"heldFlower=flower")
                val (heldBounds,held)=picture()
                try{assertEquals(originalBounds,heldBounds);assertFalse("actual room pixels change with mounted flower",original.sameAs(held))}
                finally{held.recycle()}
                val event=journal.archive()!!.getValue("events").jsonArray.single{it.jsonObject["value"]?.jsonPrimitive?.content=="flower"}.jsonObject
                assertEquals(cid,event.getValue("conversation_id").jsonPrimitive.content)
                assertEquals(cycle,event.getValue("cycle_id").jsonPrimitive.content)
                assertEquals("living",event.getValue("room").jsonPrimitive.content)
                assertEquals("human",event.getValue("actor").jsonPrimitive.content)
                assertEquals(model,event.getValue("model").jsonPrimitive.content)
                assertEquals(kotlinx.serialization.json.JsonNull,event["delivered_at"])
                state(label,"heldFlower=none")
                val (afterBounds,after)=picture()
                try{assertEquals(originalBounds,afterBounds);assertTrue("one-shot restores original picture",original.sameAs(after))}
                finally{after.recycle()}
                actualTaggedClick("rest_home_room_study");state("休憩箱画面 study","heldFlower=none")
                actualTaggedClick("rest_home_room_living");state(label,"heldFlower=none")
                assertEquals(event,journal.archive()!!.getValue("events").jsonArray.single{it.jsonObject["value"]?.jsonPrimitive?.content=="flower"}.jsonObject)
                assertEquals(saved,runBlocking{store.read()})
                checkpoint("R76_NATIVE_HELD_FLOWER_OK")
            }finally{original.recycle()}
        }
    }

    @Test fun actualFourFeatureOrdinaryMatrixAndCancellation(){
        with(Fixture()){
            assertFresh()
            val saved=runBlocking{store.saveLocal(0,RestHomeContract.initial(art.catalog,art.namedAppearance("penguin","r89-model","Synthetic model"),art.namedAppearance("cat","r89-human","Synthetic human")).copy(humanEnabled=true))}
            val persistence=NativeWorkspace.persistence(context)
            val cache=com.elementeracoast.app.core.remote.RemoteCacheStore(persistence,strictReads=true)
            val cid="r89-chat";val other="r89-reference";val model="local:fixture/model"
            val old="R89_REFERENCE_VISIBLE";val hidden="R89_REFERENCE_HIDDEN";val dual="R89_DUAL_NOTE";val extra="R89_REST_ONLY"
            val journal=com.elementeracoast.app.core.local.LocalRestJournal(persistence,art.loaded)
            val portrait=com.elementeracoast.app.core.local.LocalPortraitStore(persistence)
            val prefs=context.getSharedPreferences("coast_desktop_pet_v1",android.content.Context.MODE_PRIVATE)
            val providers=com.elementeracoast.app.core.local.LocalProviderStore(context)
            assertTrue(providers.load().isEmpty())
            providers.upsert(com.elementeracoast.app.core.local.LocalProviderConfig("fixture","Synthetic model","https://example.com/v1","offline-fixture-only",listOf("model")))
            cache.putProfile(com.elementeracoast.app.core.remote.RemoteProfile(currentChatModel=model))
            val cfg=com.elementeracoast.app.core.model.ConversationContextSettings(localModelToolsEnabled=true,localModelWriteEnabled=true)
            fun turn(id:String,text:String,done:Boolean=false,hide:Boolean=false):com.elementeracoast.app.core.remote.RemoteTurn{
                val t=com.elementeracoast.app.core.remote.RemoteTurn(id,user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant(id+"-user",text,hidden=hide))))
                return if(!done)t else t.copy(assistant=com.elementeracoast.app.core.remote.RemoteAssistantBranches(variantsByUserVariant=mapOf("0" to listOf(com.elementeracoast.app.core.remote.RemoteVariant(id+"-reply","Synthetic previous reply",modelId=model,finishReason="stop",generationSource="chat",hidden=hide)))))
            }
            cache.putConversations(listOf(com.elementeracoast.app.core.remote.RemoteConversation(cid,"Synthetic R89 ordinary"),com.elementeracoast.app.core.remote.RemoteConversation(other,"Synthetic R89 reference")))
            cache.putHistory(cid,com.elementeracoast.app.core.remote.RemoteHistory(conversationId=cid,contextSettings=cfg))
            cache.putHistory(other,com.elementeracoast.app.core.remote.RemoteHistory(conversationId=other,contextSettings=cfg,turns=listOf(turn("r89-old",old,true),turn("r89-hidden",hidden,true,true))))
            // Keep ordinary excerpt tool authorization enabled, with the
            // existing manual soil lock suppressing unrelated auto-organizer
            // requests. No special test-only production authorization.
            com.elementeracoast.app.core.local.LocalSoilStore(persistence).patch(cid,buildJsonObject{put("auto_refresh_enabled",true);put("manual_locked",true)})
            fun settings(rest:Boolean,cross:Boolean){
                val s=journal.settings()
                val before=com.elementeracoast.app.core.local.LocalRestJournal.json.decodeFromJsonElement(com.elementeracoast.app.core.local.LocalRestJournal.Settings.serializer(),s.getValue("settings"))
                journal.saveSettings(s.getValue("revision").jsonPrimitive.int,before.copy(rest_enabled=rest,excerpt_enabled=cross,rest_history=false,excerpt_history=false,excerpt_min=1))
            }
            fun mode(m:String){
                portrait.patch("self_portrait",buildJsonObject{put("write_mode",m);if(m=="autonomous")put("confirm_autonomous",true)})
            }
            data class Scenario(val index:Int,val mode:String,val cross:Boolean,val rest:Boolean,val desk:Boolean,val stream:Boolean=false,val ordinary:Boolean=cross){
                val input=if(stream)"R90 cancel ordinary stream" else "R89 ordinary matrix "+index
                val calls=java.util.concurrent.atomic.AtomicInteger()
                var names:List<String> = emptyList()
            }
            val current=java.util.concurrent.atomic.AtomicReference<Scenario>()
            val fixtureError=java.util.concurrent.atomic.AtomicReference<Throwable?>()
            val completionCalls=java.util.concurrent.atomic.AtomicInteger()
            val prefix="R89_PUBLIC_STREAM_SEGMENT_"
            val longText=(0..31).joinToString(""){prefix+it.toString().padStart(2,'0')+" "}.trimEnd()
            fun delta(content:String,finish:String?=null)= "data: "+buildJsonObject{put("choices",buildJsonArray{add(buildJsonObject{
                put("index",0);put("delta",buildJsonObject{put("content",content)});put("finish_reason",finish?.let(::JsonPrimitive)?:JsonNull)
            })})}.toString()+"\n\n"
            fun textBody(text:String)=okhttp3.ResponseBody.create(null,text)
            fun longBody():okhttp3.ResponseBody{
                val chunks=(0..31).map{delta(prefix+it.toString().padStart(2,'0')+if(it==31)"" else " ")}+listOf(delta("","stop"),"data: [DONE]\n\n")
                val source=object:okio.Source{
                    var index=0;val pending=okio.Buffer();var closed=false
                    override fun read(sink:okio.Buffer,byteCount:Long):Long{
                        if(closed)return -1
                        if(byteCount==0L)return 0L
                        if(pending.size==0L){
                            if(index>=chunks.size)return -1L
                            Thread.sleep(125)
                            if(closed)return -1L
                            pending.writeUtf8(chunks[index++])
                        }
                        return pending.read(sink,byteCount)
                    }
                    override fun timeout()=okio.Timeout.NONE
                    override fun close(){closed=true}
                }.buffer()
                return object:okhttp3.ResponseBody(){
                    override fun contentType():okhttp3.MediaType?=null
                    override fun contentLength():Long=-1L
                    override fun source():okio.BufferedSource=source
                }
            }
            fun toolChunk(calls:List<Pair<String,JsonObject>>,index:Int):String{
                val value=buildJsonObject{put("choices",buildJsonArray{add(buildJsonObject{put("index",0);put("delta",buildJsonObject{
                    put("tool_calls",buildJsonArray{calls.forEachIndexed{i,(name,args)->add(buildJsonObject{put("index",i);put("id","r89-"+index+"-"+i);put("type","function");put("function",buildJsonObject{put("name",name);put("arguments",args.toString())})})}})
                });put("finish_reason","tool_calls")})})}
                return "data: "+value+"\n\ndata: [DONE]\n\n"
            }
            val http=okhttp3.OkHttpClient.Builder().addInterceptor{chain->
                try{
                    val req=chain.request();assertEquals("example.com",req.url.host)
                    val response=if(req.url.encodedPath.endsWith("/models"))textBody("""{"data":[{"id":"model","context_length":65536,"architecture":{"input_modalities":["text"]},"supported_parameters":["tools"]}]}""")
                    else{
                        assertTrue(req.url.encodedPath.endsWith("/chat/completions"))
                        val s=requireNotNull(current.get());completionCalls.incrementAndGet();val call=s.calls.incrementAndGet()
                        val buf=okio.Buffer();requireNotNull(req.body).writeTo(buf)
                        val p=Json.parseToJsonElement(buf.readUtf8()).jsonObject
                        val source=requireNotNull(cache.history(cid)).turns.last()
                        assertEquals(s.input,source.user.variants[source.user.active].content)
                        assertNull(source.user.variants[source.user.active].restHomeIntent)
                        assertFalse("hidden reference must not reach provider",p.getValue("messages").toString().contains(hidden))
                        val names=(p["tools"] as? JsonArray).orEmpty().map{it.jsonObject.getValue("function").jsonObject.getValue("name").jsonPrimitive.content}.toSet()
                        if(s.stream){assertEquals(1,call);longBody()}
                        else if(call==1){
                            assertEquals(s.mode!="read_only","global_excerpt_propose" in names)
                            assertEquals(s.cross,"cross_window_read_recent" in names)
                            assertEquals(s.ordinary||s.rest,"rest_home_read_notes" in names)
                            assertEquals(s.ordinary||s.rest,"rest_home_write_note" in names)
                            assertEquals(s.rest,"rest_home_behavior" in names)
                            val requested=buildList<Pair<String,JsonObject>>{
                                if(s.cross)add("cross_window_read_recent" to buildJsonObject{put("conversation_id",other);put("turns",4)})
                                if(s.ordinary||s.rest)add("rest_home_read_notes" to buildJsonObject{put("query","R89_");put("limit",20)})
                                if(s.mode!="read_only")add("global_excerpt_propose" to buildJsonObject{put("proposed_body","R89 portrait "+s.index);put("reason","Synthetic authorized revision");put("change_kind","rewrite")})
                            }
                            s.names=requested.map{it.first}
                            if(requested.isEmpty())textBody(delta("R89 ordinary reply "+s.index,"stop")+"data: [DONE]\n\n")else textBody(toolChunk(requested,s.index))
                        }else{
                            assertEquals(2,call)
                            val results=p.getValue("messages").jsonArray.map{it.jsonObject}.filter{it["role"]==JsonPrimitive("tool")}.takeLast(s.names.size)
                            assertEquals(s.names.size,results.size)
                            for((i,result) in results.withIndex()){
                                val raw=result.getValue("content").jsonPrimitive.content
                                val value=Json.parseToJsonElement(raw).jsonObject
                                assertEquals(JsonPrimitive(true),value["ok"])
                                when(s.names[i]){
                                    "cross_window_read_recent"->{assertTrue(raw.contains(old));assertFalse(raw.contains(hidden))}
                                    "rest_home_read_notes"->{assertEquals(s.ordinary&&s.rest,raw.contains(dual));assertEquals(s.rest,raw.contains(extra))}
                                    "global_excerpt_propose"->assertEquals(JsonPrimitive(if(s.mode=="candidate")"pending" else "applied"),value["status"])
                                }
                            }
                            textBody(delta("R89 ordinary reply "+s.index,"stop")+"data: [DONE]\n\n")
                        }
                    }
                    okhttp3.Response.Builder().request(req).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("fixture").body(response).build()
                }catch(t:Throwable){fixtureError.compareAndSet(null,t);throw java.io.IOException("synthetic provider assertion",t)}
            }.build()
            val priorScale=device.executeShellCommand("settings get global animator_duration_scale").trim()
            device.executeShellCommand("settings put global animator_duration_scale 1")
            try{
                val launch=requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
                context.startActivity(Intent(launch).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                await("打开侧边栏",true)
                val activity=requireNotNull(resumedCoastActivity(inst)) as com.elementeracoast.app.MainActivity
                lateinit var vm:com.elementeracoast.app.feature.shell.CoastShellViewModel
                inst.runOnMainSync{
                    vm=androidx.lifecycle.ViewModelProvider(activity,com.elementeracoast.app.feature.shell.CoastShellViewModel.factory(activity.applicationContext))[com.elementeracoast.app.feature.shell.CoastShellViewModel::class.java]
                    val backend=vm.javaClass.getDeclaredField("backend").apply{isAccessible=true}.get(vm) as com.elementeracoast.app.feature.shell.CoastBackendGraph
                    val repo=backend.chat;assertEquals("LocalDirectChatRepository",repo.javaClass.simpleName)
                    val field=repo.javaClass.getDeclaredField("client").apply{isAccessible=true}
                    val fixture=com.elementeracoast.app.core.local.LocalProviderClient(http)
                    field.set(repo,fixture);assertSame(fixture,field.get(repo))
                    vm.selectConversation(cid)
                }
                awaitCondition("r89_actual_chat_source",60){vm.state.value.activeConversationId==cid&&!vm.state.value.historyLoading&&vm.state.value.currentModel==model}
                val lane="桌宠活动区"
                fun setDesk(value:Boolean){
                    assertTrue(prefs.edit().putBoolean("enabled",value).putBoolean("activity",true).putString("output","abstract").putBoolean("shareInputDuration",false).commit())
                }
                fun observeComposer(stage:String,s:Scenario){
                    val root=freshRoot()
                    val field=findNode("chat_composer_input",root)
                    val primary=findNode("chat_composer_primary",root)
                    val v=vm.state.value
                    val raw=primary?.contentDescription?.toString()
                    val semantic=when{
                        primary==null -> "missing"
                        raw==null -> "null"
                        raw.isEmpty() -> "empty"
                        raw in setOf("发送","停止","通话") -> raw
                        else -> "other"
                    }
                    fun descendants(node:android.view.accessibility.AccessibilityNodeInfo?,depth:Int=0):List<String>{
                        if(node==null||depth>=8)return emptyList()
                        return (0 until node.childCount).flatMap{i->
                            val child=node.getChild(i)
                            listOfNotNull(child?.contentDescription?.toString()?.takeIf{it in setOf("发送","停止","通话")})+descendants(child,depth+1)
                        }
                    }
                    val childNames=descendants(primary)
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_composer","case="+s.index+";stage="+stage+";streaming="+v.isStreaming+";finalizing="+v.isFinalizing+";background="+v.backgroundGeneration+";loading="+v.historyLoading+";recovery="+(v.historyRecovery!=null)+";draftLength="+v.composerDraft.length+";draftMatches="+(v.composerDraft==s.input)+";inputEnabled="+field?.isEnabled+";inputVisible="+field?.isVisibleToUser+";inputLength="+(field?.text?.length?:-1)+";action="+semantic+";actionEnabled="+primary?.isEnabled+";actionVisible="+primary?.isVisibleToUser+";actionClickable="+primary?.isClickable+";actionNameLength="+(raw?.length?:-1)+";childActionNames="+childNames.joinToString(",")+";actionClass="+(primary?.className?.toString()?.substringAfterLast('.')?:"missing"))})
                }
                fun idle():Boolean{
                    val v=vm.state.value
                    return !v.isStreaming&&!v.isFinalizing&&!v.backgroundGeneration&&!v.historyLoading&&v.historyRecovery==null
                }
                fun primaryAction(label:String,s:Scenario):android.view.accessibility.AccessibilityNodeInfo{
                    try{
                        awaitCondition("r92_actual_action_"+s.index+"_"+label,10){
                            val primary=findNode("chat_composer_primary",freshRoot())
                            primary?.isEnabled==true&&primary.isVisibleToUser&&primary.isClickable&&primary.contentDescription?.toString()==label
                        }
                        val root=freshRoot()
                        val primary=requireNotNull(findNode("chat_composer_primary",root))
                        assertEquals(label,primary.contentDescription?.toString())
                        assertTrue(primary.isEnabled&&primary.isVisibleToUser&&primary.isClickable)
                        assertTrue(primary.actionList.any{it.id==android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK})
                        fun countTag(node:android.view.accessibility.AccessibilityNodeInfo?):Int{
                            if(node==null)return 0
                            return (if(node.viewIdResourceName?.substringAfterLast('/')=="chat_composer_primary")1 else 0)+(0 until node.childCount).sumOf{countTag(node.getChild(it))}
                        }
                        fun countNames(node:android.view.accessibility.AccessibilityNodeInfo?):Int{
                            if(node==null)return 0
                            return (if(node.contentDescription?.toString() in setOf("发送","停止","通话"))1 else 0)+(0 until node.childCount).sumOf{countNames(node.getChild(it))}
                        }
                        assertEquals("unique real composer owner",1,countTag(root))
                        assertEquals("one accessible action name, no duplicate icon announcement",1,countNames(primary))
                        observeComposer("named_"+label,s)
                        return primary
                    }catch(e:Throwable){observeComposer("semantic_failed_"+label,s);throw e}
                }
                fun action(label:String,s:Scenario){
                    val primary=primaryAction(label,s)
                    assertTrue("actual composer semantic click dispatched once",primary.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                }
                fun send(s:Scenario){
                    current.set(s)
                    fixtureError.get()?.let{throw AssertionError("synthetic provider assertion",it)}
                    observeComposer("before_input",s)
                    awaitCondition("r90_ready_input_"+s.index,10){
                        val field=findNode("chat_composer_input",freshRoot())
                        idle()&&field?.isEnabled==true&&field.isVisibleToUser&&field.actionList.any{it.id==android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT}
                    }
                    val field=requireNotNull(findNode("chat_composer_input",freshRoot()))
                    val args=android.os.Bundle().apply{putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,s.input)}
                    assertTrue("actual composer set text dispatched once",field.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT,args))
                    observeComposer("after_input_dispatch",s)
                    try{
                        awaitCondition("r90_draft_arrived_"+s.index,10){vm.state.value.composerDraft==s.input&&idle()}
                        observeComposer("draft_arrived",s)
                        action("发送",s)
                    }catch(e:Throwable){observeComposer("input_or_action_failed",s);throw e}
                    awaitCondition("r90_provider_started_"+s.index,45){s.calls.get()>0||fixtureError.get()!=null}
                    fixtureError.get()?.let{throw AssertionError("synthetic provider assertion",it)}
                }
                fun settle(s:Scenario,expected:String):com.elementeracoast.app.core.remote.RemoteTurn{
                    awaitCondition("r89_history_"+s.index,60){
                        fixtureError.get()?.let{throw AssertionError("synthetic provider assertion",it)}
                        val t=cache.history(cid)?.turns?.lastOrNull()
                        val a=t?.assistant?.variantsByUserVariant?.get(t.user.active.toString())?.lastOrNull()
                        idle()&&t?.user?.variants?.getOrNull(t.user.active)?.content==s.input&&a?.finishReason=="stop"
                    }
                    val t=requireNotNull(cache.history(cid)).turns.last()
                    val a=t.assistant.variantsByUserVariant.getValue(t.user.active.toString()).last()
                    assertEquals(expected,a.content.trimEnd())
                    awaitCondition("r89_visible_reply_"+s.index){vm.state.value.messages.any{it.remoteVariantId==a.id&&it.text.trimEnd()==expected}}
                    assertEquals(if(s.names.isEmpty())1 else 2,s.calls.get())
                    observeComposer("settled",s)
                    assertTrue("accepted draft cleared",vm.state.value.composerDraft.isEmpty())
                    return t
                }
                // R89 normal long flow is independently green. Exercise only
                // the missing actual stop action and lifecycle without replay.
                mode("read_only");settings(false,false);setDesk(true)
                state(lane,"mode=pet;actors=2")
                val slow=Scenario(-1,"read_only",false,false,true,true)
                // Observe the idle action without invoking its placeholder.
                primaryAction("通话",slow)
                send(slow)
                checkpoint("R92_NATIVE_COMPOSER_SEND_NAME_OK")
                awaitCondition("r90_pet_output",10){stateOf(lane,freshRoot())?.contains(";phase=output;")==true&&DesktopPetLifecycleObservation.activeMotions()>0&&vm.state.value.messages.lastOrNull()?.text?.contains(prefix)==true}
                val visible=vm.state.value.messages.last().text
                assertTrue(longText.startsWith(visible))
                assertNotNull(device.findObject(By.text("≋ ∴ ·")))
                assertFalse(visible.contains(hidden))
                action("停止",slow)
                checkpoint("R92_NATIVE_COMPOSER_STOP_NAME_OK")
                awaitCondition("r90_cancel_settled",30){
                    val last=cache.history(cid)?.turns?.lastOrNull()
                    idle()&&last?.user?.variants?.getOrNull(last.user.active)?.content==slow.input&&last.assistant.variantsByUserVariant[last.user.active.toString()]?.lastOrNull()?.finishReason=="cancelled"
                }
                val cancelled=requireNotNull(cache.history(cid))
                val cancelledTurn=cancelled.turns.last()
                val partial=cancelledTurn.assistant.variantsByUserVariant.getValue(cancelledTurn.user.active.toString()).single()
                assertTrue(partial.content.startsWith(visible)&&longText.startsWith(partial.content)&&partial.content.length<longText.length)
                assertFalse(partial.content.contains(hidden))
                awaitCondition("r90_cancel_visible"){vm.state.value.messages.any{it.remoteVariantId==partial.id&&it.text==partial.content}}
                awaitCondition("r90_cancel_pet_idle"){stateOf(lane,freshRoot())?.contains(";phase=idle;")==true&&DesktopPetLifecycleObservation.activeMotions()==0}
                assertEquals(1,slow.calls.get())
                assertTrue(device.pressHome())
                awaitCondition("r90_cancel_background"){DesktopPetLifecycleObservation.activeLoops()==0&&DesktopPetLifecycleObservation.activeMotions()==0}
                context.startActivity(Intent(launch).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                state(lane,"mode=pet;actors=2")
                awaitCondition("r90_cancel_return"){stateOf(lane,freshRoot())?.contains(";phase=idle;")==true&&DesktopPetLifecycleObservation.activeMotions()==0&&vm.state.value.messages.any{it.remoteVariantId==partial.id&&it.text==partial.content}}
                assertEquals(cancelled,cache.history(cid));assertEquals(1,slow.calls.get())
                primaryAction("通话",slow)
                checkpoint("R92_NATIVE_COMPOSER_NAMES_OK")
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_composer","case=cancel;partialChars="+partial.content.length+";requests=1;history=cancelled;return=idle;noReplay=true")})
                checkpoint("R90_NATIVE_LONG_CANCEL_OK")
                setDesk(false)
                // Use a different source for seed-only notes so the actual
                // currently displayed ordinary history is not rewritten.
                settings(true,true)
                fun seed(id:String,body:String,kind:String,ordinary:Boolean=false){
                    val h=requireNotNull(cache.history(other));cache.putHistory(other,h.copy(turns=h.turns+turn(id,"Synthetic "+id)))
                    val session=requireNotNull(com.elementeracoast.app.core.local.LocalToolSession.open(persistence,other,id,com.elementeracoast.app.core.remote.RemoteCrossWindowRequest("off"),com.elementeracoast.app.core.remote.RemoteDeskSlip(contextBudget=com.elementeracoast.app.core.remote.RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=art.loaded))
                    if(kind!="none"){
                        val result=session.execute(id,"rest_home_write_note",buildJsonObject{put("kind",kind);put("body",body);if(ordinary){put("ordinary",true);put("reason","fixture");put("emotion","calm");put("energy","low")}}.toString())
                        assertTrue("authoritative fixture seed",result.ok)
                    }
                    val done=h.copy(turns=h.turns+turn(id,"Synthetic "+id,true))
                    cache.putHistory(other,done);journal.observe(other,done)
                }
                seed("r89-warm","","none")
                seed("r89-enter",dual,"enter",true)
                seed("r89-extra",extra,"extra")
                val active=journal.settings().getValue("active_cycle")
                assertTrue(active is JsonObject)
                val notes=journal.notes(buildJsonObject{put("limit",20)}).getValue("items").jsonArray.map{it.jsonObject.getValue("id")}.toSet()
                val rows=buildList{
                    for((mi,m) in listOf("read_only","candidate","autonomous").withIndex())for(mask in 0..7)add(Scenario(mi*8+mask,m,mask and 1!=0,mask and 2!=0,mask and 4!=0))
                    add(Scenario(24,"read_only",true,true,true,ordinary=false))
                    add(Scenario(25,"read_only",false,true,true,ordinary=true))
                }
                for(s in rows){
                    val m=s.mode
                    observeComposer("previous_settled",s)
                    assertTrue(idle())
                    mode(m);settings(s.rest,s.ordinary);setDesk(s.desk)
                    inst.runOnMainSync{vm.setContextSettings(cfg.copy(crossWindowAuto=s.cross))}
                    awaitCondition("r90_context_"+s.index){idle()&&vm.state.value.contextSettings.crossWindowAuto==s.cross&&cache.history(cid)?.contextSettings?.crossWindowAuto==s.cross}
                    observeComposer("settings_confirmed",s)
                    if(s.desk&&s.rest)state(lane,"mode=door;actors=2")
                    else awaitCondition("r89_desk_hidden_"+s.index,20){stateOf(lane,freshRoot())==null}
                    assertEquals(active,journal.settings().getValue("active_cycle"))
                    val before=requireNotNull(portrait.read("self_portrait"))
                    send(s);val done=settle(s,"R89 ordinary reply "+s.index)
                    val after=requireNotNull(portrait.read("self_portrait"))
                    val revision=before.root.getValue("revision").jsonPrimitive.int
                    when(m){
                        "read_only"->{assertEquals(before.root,after.root);assertEquals(before.candidates,after.candidates);assertEquals(before.revisions,after.revisions)}
                        "candidate"->{
                            assertEquals(before.root,after.root);assertEquals(before.revisions,after.revisions)
                            val candidate=after.candidates.single{it["proposed_body"]==JsonPrimitive("R89 portrait "+s.index)}
                            assertEquals(before.candidates.size+1,after.candidates.size)
                            portrait.confirm("self_portrait",candidate.getValue("id").jsonPrimitive.content,com.elementeracoast.app.core.remote.RemoteGlobalExcerptConfirmRequest("confirm",null,"user"))
                            assertEquals(revision+1,portrait.read("self_portrait")!!.root.getValue("revision").jsonPrimitive.int)
                        }
                        else->{
                            assertEquals(revision+1,after.root.getValue("revision").jsonPrimitive.int)
                            assertEquals("R89 portrait "+s.index,portrait.body("self_portrait"))
                            assertEquals(before.candidates,after.candidates);assertEquals(before.revisions.size+1,after.revisions.size)
                            val row=after.revisions.last();assertEquals(JsonPrimitive("autonomous"),row["confirmation_mode"]);assertEquals(JsonPrimitive(done.id),row["source_message_id"])
                        }
                    }
                    assertEquals(active,journal.settings().getValue("active_cycle"))
                    assertEquals(notes,journal.notes(buildJsonObject{put("limit",20)}).getValue("items").jsonArray.map{it.jsonObject.getValue("id")}.toSet())
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_matrix","r90="+s.index+";mode="+m+";cross="+s.cross+";ordinary="+s.ordinary+";rest="+s.rest+";desk="+s.desk+";requests="+s.calls.get()+";cycle=frozen;visibleHistory=ok")})
                }
                setDesk(false)
                assertEquals(saved,runBlocking{store.read()});assertFalse(prefs.getBoolean("shareInputDuration",false))
                assertNull(fixtureError.get())
                // 24 ordinary combinations + two independent cross/ordinary cases + cancellation.
                assertEquals(51,completionCalls.get())
                checkpoint("R90_NATIVE_ORDINARY_MATRIX_OK")
                checkpoint("R90_NATIVE_INDEPENDENT_HISTORY_OK")
            }finally{
                if(priorScale=="null")device.executeShellCommand("settings delete global animator_duration_scale")else device.executeShellCommand("settings put global animator_duration_scale "+priorScale)
            }
        }
    }

    @Test fun actualOrdinaryModelBehaviorMotion()=checkOrdinaryModelBehaviorMotion(false)
    @Test fun actualLocalTracksInOrdinaryRoom()=checkOrdinaryModelBehaviorMotion(true)
    @Test fun actualRoomPerformanceProfile()=checkOrdinaryModelBehaviorMotion(true,profile=true)
    private fun checkOrdinaryModelBehaviorMotion(localTracks:Boolean,profile:Boolean=false){
        with(Fixture(if(profile)"com.elementeracoast.app.resthomevalidation" else "com.elementeracoast.app")){
            assertFresh()
            val saved=if(!localTracks)seedHousehold() else runBlocking{
                store.saveLocal(0,RestHomeContract.initial(art.catalog,art.namedAppearance("penguin","r85-model","Synthetic model"),art.namedAppearance("cat","r85-human","Synthetic human")).copy(humanEnabled=true))
            }
            val persistence=NativeWorkspace.persistence(context)
            val cache=com.elementeracoast.app.core.remote.RemoteCacheStore(persistence,strictReads=true)
            val cid="r80-motion-source";val model="local:fixture/model"
            val providers=com.elementeracoast.app.core.local.LocalProviderStore(context)
            assertTrue(providers.load().isEmpty())
            providers.upsert(com.elementeracoast.app.core.local.LocalProviderConfig("fixture","Synthetic model","https://example.com/v1","offline-fixture-only",listOf("model")))
            cache.putProfile(com.elementeracoast.app.core.remote.RemoteProfile(currentChatModel=model))
            assertNotNull(providers.resolve(model))
            cache.putConversations(listOf(com.elementeracoast.app.core.remote.RemoteConversation(cid,"Synthetic motion source")))
            val cfg=com.elementeracoast.app.core.model.ConversationContextSettings(localModelToolsEnabled=true,localModelWriteEnabled=true)
            val entry=com.elementeracoast.app.core.remote.RemoteTurn("r80-entry",user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("r80-entry-user","Synthetic entry"))))
            val initial=com.elementeracoast.app.core.remote.RemoteHistory(conversationId=cid,contextSettings=cfg,turns=listOf(entry))
            cache.putHistory(cid,initial)
            val journal=com.elementeracoast.app.core.local.LocalRestJournal(persistence,art.loaded)
            journal.saveSettings(0,com.elementeracoast.app.core.local.LocalRestJournal.Settings(rest_enabled=true))
            val session=requireNotNull(com.elementeracoast.app.core.local.LocalToolSession.open(persistence,cid,entry.id,com.elementeracoast.app.core.remote.RemoteCrossWindowRequest("off"),com.elementeracoast.app.core.remote.RemoteDeskSlip(contextBudget=com.elementeracoast.app.core.remote.RemoteDeskContextBudget(comfortCeiling=16000)),model))
            val entered=session.execute("r80-enter","rest_home_write_note","""{"kind":"enter","body":"Synthetic entry","reason":"fixture","emotion":"calm","energy":"low"}""")
            assertTrue(entered.output,entered.ok)
            val cycle=journal.settings().getValue("active_cycle").jsonObject.getValue("id").jsonPrimitive.content
            val done=initial.copy(turns=listOf(entry.copy(assistant=com.elementeracoast.app.core.remote.RemoteAssistantBranches(variantsByUserVariant=mapOf("0" to listOf(com.elementeracoast.app.core.remote.RemoteVariant("r80-entry-reply","Synthetic reply",modelId=model,finishReason="stop",generationSource="chat")))))))
            cache.putHistory(cid,done);journal.observe(cid,done)
            com.elementeracoast.app.core.local.LocalSoilStore(persistence).patch(cid,buildJsonObject{put("auto_refresh_enabled",false)})
            val launch=requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
            val priorScale=device.executeShellCommand("settings get global animator_duration_scale").trim()
            device.executeShellCommand("settings put global animator_duration_scale 1")
            val calls=java.util.concurrent.atomic.AtomicInteger()
            val roundSources=java.util.concurrent.ConcurrentHashMap<Int,Pair<String,String>>()
            val gate=java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CountDownLatch?>()
            val fixtureError=java.util.concurrent.atomic.AtomicReference<Throwable?>()
            fun tool(id:String,args:JsonObject):String{
                val chunk=buildJsonObject{put("choices",buildJsonArray{add(buildJsonObject{put("delta",buildJsonObject{put("tool_calls",buildJsonArray{add(buildJsonObject{put("index",0);put("id",id);put("function",buildJsonObject{put("name","rest_home_behavior");put("arguments",args.toString())})})})});put("finish_reason","tool_calls")})})}
                return "data: "+chunk+"\n\ndata: [DONE]\n\n"
            }
            // Test APK only: replace the existing repository's injected client at
            // the provider boundary. The actual MainActivity, VM, source picker,
            // ordinary send/history, tool grant, and room renderer remain intact.
            val http=okhttp3.OkHttpClient.Builder().addInterceptor{chain->
                try{
                    val req=chain.request();assertEquals("example.com",req.url.host)
                    val response=if(req.url.encodedPath.endsWith("/models"))200 to """{"data":[{"id":"model","context_length":65536,"architecture":{"input_modalities":["text"]},"supported_parameters":["tools"]}]}"""
                    else{
                        assertTrue(req.url.encodedPath.endsWith("/chat/completions"))
                        val buf=okio.Buffer();req.body!!.writeTo(buf);val payload=Json.parseToJsonElement(buf.readUtf8()).jsonObject
                        val call=calls.incrementAndGet();val step=(call-1)%3;val round=(call-1)/3
                        when(step){
                            0->{
                                assertTrue(payload.getValue("tools").toString().contains("rest_home_behavior"))
                                val source=requireNotNull(cache.history(cid)).turns.last()
                                val user=source.user.variants[source.user.active]
                                assertEquals(cycle,user.restHomeIntent?.cycle_id)
                                assertEquals("Synthetic motion "+round,user.content)
                                val lastUser=payload.getValue("messages").jsonArray.map{it.jsonObject}.last{it["role"]==JsonPrimitive("user")}
                                assertEquals(JsonPrimitive(user.content),lastUser["content"])
                                assertNull(roundSources.putIfAbsent(round,source.id to user.id))
                                200 to tool("r80-read-"+round,buildJsonObject{put("action","read");put("room","living")})
                            }
                            1->{
                                val read=Json.parseToJsonElement(payload.getValue("messages").jsonArray.last().jsonObject.getValue("content").jsonPrimitive.content).jsonObject
                                assertEquals(JsonPrimitive(true),read["ok"])
                                200 to tool("r80-use-"+round,buildJsonObject{put("action","use");put("room","living");for(k in listOf("appearance_revision","base_event_id","anchor_event_id","layout_revision"))put(k,read.getValue(k));put("pose",if(profile||round==0||round==2)"sit" else "idle");put("prop",if(profile||round==0||round==2)"book" else "none");put("short",if(profile||round==0||round==2)"cheer" else "sad")})
                            }
                            else->{
                                val result=Json.parseToJsonElement(payload.getValue("messages").jsonArray.last().jsonObject.getValue("content").jsonPrimitive.content).jsonObject
                                assertEquals(JsonPrimitive(true),result["created"])
                                assertEquals(if(round==0)JsonNull else JsonPrimitive("sit"),(journal.settings(cid,model,"living")["model_behavior"] as? JsonObject)?.get("pose")?:JsonNull)
                                assertTrue("fixture final gated",requireNotNull(gate.get()).await(45,java.util.concurrent.TimeUnit.SECONDS))
                                if(round==1&&!profile)503 to """{"error":{"message":"Synthetic provider failure"}}"""
                                else 200 to "data: {\"choices\":[{\"delta\":{\"content\":\"Synthetic motion reply\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"
                            }
                        }
                    }
                    okhttp3.Response.Builder().request(req).protocol(okhttp3.Protocol.HTTP_1_1).code(response.first).message("fixture").body(okhttp3.ResponseBody.create(null,response.second)).build()
                }catch(t:Throwable){fixtureError.compareAndSet(null,t);throw java.io.IOException("synthetic provider assertion",t)}
            }.build()
            try{
                context.startActivity(Intent(launch).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                await("打开侧边栏",true)
                val activity=requireNotNull(resumedCoastActivity(inst)) as com.elementeracoast.app.MainActivity
                inst.runOnMainSync{
                    val vm=androidx.lifecycle.ViewModelProvider(activity,com.elementeracoast.app.feature.shell.CoastShellViewModel.factory(activity.applicationContext))[com.elementeracoast.app.feature.shell.CoastShellViewModel::class.java]
                    val backend=com.elementeracoast.app.feature.shell.CoastShellViewModel::class.java.getDeclaredField("backend").apply{isAccessible=true}.get(vm) as com.elementeracoast.app.feature.shell.CoastBackendGraph
                    val repo=backend.chat
                    assertEquals("LocalDirectChatRepository",repo.javaClass.simpleName)
                    val field=repo.javaClass.getDeclaredField("client").apply{isAccessible=true}
                    val fixture=com.elementeracoast.app.core.local.LocalProviderClient(http)
                    field.set(repo,fixture);assertSame(fixture,field.get(repo))
                }
                // Only this startup navigation may encounter a replaced
                // UiAutomator node while the real drawer is being composed.
                // Retry selection/inspection, never an already dispatched click.
                fun navigationClick(label:String,description:Boolean=false){
                    var target:UiObject2?=null
                    awaitCondition("ordinary_navigation_"+label,90){
                        try{
                            val current=device.findObject((if(description)By.desc(label)else By.text(label)).enabled(true))
                            val bounds=current?.visibleBounds
                            if(current!=null&&bounds!=null&&bounds.width()>0&&bounds.height()>0){
                                target=current;true
                            }else false
                        }catch(_:androidx.test.uiautomator.StaleObjectException){target=null;false}
                    }
                    requireNotNull(target).click()
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_navigation","ordinary_startup="+label+";dispatched=once")})
                }
                navigationClick("打开侧边栏",true);navigationClick("Synthetic motion source")
                navigationClick("打开侧边栏",true);navigationClick("海岸日报");enterHome()
                checkpoint("R86_NATIVE_ORDINARY_NAVIGATION_OK")
                val label="休憩箱画面 living";state(label,"actors=2")
                val page="rest_home_page"
                fun scroll(forward:Boolean,until:()->Boolean){
                    val seen=mutableSetOf<Int>()
                    while(!until()){
                        awaitCondition("motion_scroll_settled"){findNode(page)?.stateDescription?.toString()?.contains(";moving=false")==true}
                        val node=requireNotNull(findNode(page));val fields=node.stateDescription.toString().split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
                        val before=requireNotNull(fields["scroll"]?.toIntOrNull());assertTrue("scroll must make progress",seen.add(before))
                        val action=if(forward)android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                        assertTrue("actual scroll action advertised",node.actionList.any{it.id==action});assertTrue(node.performAction(action))
                        awaitCondition("motion_scroll_progress"){val s=findNode(page)?.stateDescription?.toString().orEmpty();s.contains(";moving=false")&&s.substringAfter(";scroll=").substringBefore(";").toIntOrNull()?.let{it!=before}==true}
                    }
                }
                fun top(){scroll(false){findNode(page)?.stateDescription?.toString()?.contains(";scroll=0;")==true}}
                fun send(round:Int){
                    gate.set(java.util.concurrent.CountDownLatch(1))
                    scroll(true){visibleTagged("rest_home_composer",page)!=null}
                    requireNotNull(visibleTagged("rest_home_composer",page)).setText("Synthetic motion "+round)
                    // Dismiss the real IME if shown; do not navigate away.
                    if(findNode("rest_home_composer")?.isFocused==true)device.pressBack()
                    scroll(true){visibleTagged("rest_home_send",page)!=null}
                    actualTaggedClick("rest_home_send",page)
                    awaitCondition("actual_provider_round_"+round,45){fixtureError.get()!=null||calls.get()>=(round+1)*3}
                    fixtureError.get()?.let{throw AssertionError("synthetic provider assertion",it)}
                    top()
                }
                fun shot():String{
                    val b=android.graphics.Rect(await(label,true).visibleBounds)
                    val screen=requireNotNull(inst.uiAutomation.takeScreenshot())
                    val pixels=IntArray(b.width()*b.height())
                    try{screen.getPixels(pixels,0,b.width(),b.left,b.top,b.width(),b.height())}finally{screen.recycle()}
                    val buf=java.nio.ByteBuffer.allocate(pixels.size*4);buf.asIntBuffer().put(pixels)
                    return java.security.MessageDigest.getInstance("SHA-256").digest(buf.array()).joinToString(""){"%02x".format(it)}
                }
                fun settled(round:Int){awaitCondition("ordinary_reply_settled_"+round,60){
                    fixtureError.get()?.let{throw AssertionError("synthetic provider assertion",it)}
                    val rows=journal.archive()?.get("events")?.jsonArray.orEmpty().filter{it.jsonObject["kind"]==JsonPrimitive("behavior")}
                    val source=roundSources[round]?:return@awaitCondition false
                    val history=requireNotNull(cache.history(cid))
                    val turn=history.turns.lastOrNull()?:return@awaitCondition false
                    val user=turn.user.variants[turn.user.active]
                    val replies=turn.assistant.variantsByUserVariant[turn.user.active.toString()].orEmpty()
                    val event=rows.singleOrNull{it.jsonObject["source_turn_id"]==JsonPrimitive(source.first)}?.jsonObject
                    val exact=turn.id==source.first&&user.id==source.second&&rows.size==round+1&&
                        event?.get("source_user_id")==JsonPrimitive(user.id)&&event?.get("model")==JsonPrimitive(model)
                    // A 503 before any assistant text is persisted on the actual
                    // user variant by failedHistory, not as an invented assistant reply.
                    exact&&(if(round==1&&!profile)user.errorDetail.orEmpty().contains("local_provider_http")&&user.errorDetail.orEmpty().contains("HTTP 503")&&replies.isEmpty()
                        else user.errorDetail.isNullOrBlank()&&replies.size==1&&replies.single().finishReason=="stop"&&replies.single().content=="Synthetic motion reply")
                }
                    checkpoint(if(round==1&&!profile)"R82_NATIVE_ORDINARY_FAILURE_HISTORY_OK" else "R82_NATIVE_ORDINARY_SUCCESS_HISTORY_OK")
                }
                if(profile){
                    // All windows are fixed-length and use the same real room
                    // and ordinary provider/tool settlement. No AX, screenshot,
                    // shell command, or polling is done in the quiet intervals.
                    fun reportWindow(name:String,measured:RestHomeWindowFrameSample,allowEmpty:Boolean=false){
                        measured.close()
                        inst.sendStatus(2,android.os.Bundle().apply{putString("coast_window_metrics","scenario="+name+";"+measured.summary(allowEmpty))})
                    }
                    fun rasterReport(name:String,since:Long):List<RestHomeObservation.Event>{
                        val events=RestHomeObservation.snapshot().filter{it.ms>=since&&it.stage=="MOTION_RASTER"}
                        val scene=RestHomeObservation.snapshot().filter{it.ms>=since&&it.stage=="RENDER_START"}
                        inst.sendStatus(2,android.os.Bundle().apply{putString("coast_perf_profile","scenario="+name+";rasterCount="+events.size+";roomRenderStarts="+scene.size)})
                        for(event in events)inst.sendStatus(2,android.os.Bundle().apply{putString("coast_perf_raster","scenario="+name+";"+event.detail)})
                        return events
                    }
                    fun idle(name:String){
                        state(label,"shortMotion=none")
                        SystemClock.sleep(600)
                        val since=SystemClock.elapsedRealtime()
                        val measured=RestHomeWindowFrameSample(inst)
                        try{SystemClock.sleep(4500)}finally{reportWindow(name,measured,true)}
                        assertTrue("no authored animation raster during idle",rasterReport(name,since).isEmpty())
                    }
                    idle("static_before")
                    var persistent:String?=null
                    for(round in 0..2){
                        send(round)
                        val name=when(round){0->"cold_quiet";1->"warm_quiet";else->"warm_observed"}
                        val measured=RestHomeWindowFrameSample(inst)
                        val since=SystemClock.elapsedRealtime()
                        val gateNano=System.nanoTime()
                        val shots=linkedSetOf<String>()
                        try{
                            gate.get()!!.countDown()
                            if(round<2)SystemClock.sleep(4500)
                            else{
                                state(label,"shortMotion=master")
                                repeat(5){shots.add(shot());SystemClock.sleep(125)}
                                SystemClock.sleep((since+4500-SystemClock.elapsedRealtime()).coerceAtLeast(0))
                            }
                        }finally{reportWindow(name,measured)}
                        val raster=rasterReport(name,since)
                        assertTrue("actual authored motion samples "+name,raster.size>=3)
                        val events=RestHomeObservation.snapshot().filter{it.nano>=gateNano}
                        val began=events.single{it.stage=="MOTION_BEGIN"}.nano
                        val ended=events.single{it.stage=="MOTION_END"}.nano
                        val firstDraw=events.first{it.stage=="MOTION_DRAW"&&it.detail.contains("mode=master")}.nano
                        val restoredDraw=events.first{it.nano>=ended&&it.stage=="MOTION_DRAW"&&it.detail.contains("mode=none")}.nano
                        assertTrue(gateNano<=began&&began<=firstDraw&&firstDraw<ended&&ended<=restoredDraw)
                        assertTrue("actual animation duration",ended-began in 2_900_000_000L..4_000_000_000L)
                        for((phase,range) in listOf("commit_first_draw" to (gateNano to firstDraw),"stable_motion" to (firstDraw to ended),"restore_draw" to (ended to restoredDraw),"settled_tail" to (restoredDraw to System.nanoTime()))){
                            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_window_metrics","scenario="+name+";window="+phase+";"+measured.phaseSummary(range.first,range.second,events))})
                        }
                        for(e in events.filter{it.stage in setOf("ORDINARY_ACCEPTED","JOURNAL_REFRESH_BEGIN","JOURNAL_REFRESH_READY","RENDER_START","FRAME_READY","MOTION_PREPARE","MOTION_BEGIN","MOTION_PUBLISH","MOTION_DRAW","MOTION_END","MOTION_RASTER")}){
                            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_perf_timeline","scenario="+name+";offsetUs="+(e.nano-gateNano)/1000+";stage="+e.stage+";"+e.detail)})
                        }
                        state(label,"behaviorPose=sit;behaviorProp=book;shortMotion=none")
                        settled(round)
                        val final=shot()
                        if(persistent==null)persistent=final else assertEquals("persistent pixel restoration across same action",persistent,final)
                        if(round==2)assertTrue("actual observed full scene frame diversity",shots.size>=3)
                        val fields=stateOf(label,freshRoot()).orEmpty().split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
                        assertEquals("penguin",fields["modelBody"])
                        assertTrue(fields.getValue("liveCacheBytes").toLong() in 1..(48L*1024*1024))
                        inst.sendStatus(2,android.os.Bundle().apply{putString("coast_perf_profile","scenario="+name+";observedDistinct="+shots.size+";persistentHash="+final+";"+fields.filterKeys{it in setOf("layers","actors","hits","misses","canvasWidth","canvasHeight","cacheBytes","liveCacheBytes")}.entries.joinToString(";"){it.key+"="+it.value})})
                    }
                    idle("static_after")
                    device.executeShellCommand("settings put global animator_duration_scale 0")
                    awaitCondition("profile_reduced_setting"){!android.animation.ValueAnimator.areAnimatorsEnabled()}
                    send(3);gate.get()!!.countDown()
                    state(label,"shortMotion=reduced")
                    val reduced=shot();SystemClock.sleep(250);assertEquals(reduced,shot())
                    val closedBefore=RestHomeRenderCache.closedPages.get()
                    assertTrue(device.pressHome())
                    awaitCondition("profile_background_cache_closed"){RestHomeRenderCache.closedPages.get()>closedBefore}
                    val since=SystemClock.elapsedRealtime()
                    SystemClock.sleep(4500)
                    assertTrue("background emits no motion raster",rasterReport("background",since).isEmpty())
                    context.startActivity(Intent(launch).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    state(label,"behaviorPose=sit;behaviorProp=book;shortMotion=none")
                    assertEquals(persistent,shot())
                    settled(3)
                    actualTaggedClick("rest_home_room_study");state("休憩箱画面 study","shortMotion=none")
                    actualTaggedClick("rest_home_room_living");state(label,"behaviorPose=sit;behaviorProp=book;shortMotion=none")
                    assertEquals(persistent,shot())
                    assertEquals(12,calls.get());assertNull(fixtureError.get());assertEquals(saved,runBlocking{store.read()})
                    // Verify the narrow source-reuse premise directly against
                    // all locked non-snake painter outputs, not a new pose curve.
                    for(body in art.bodies.keys.filter{it!="snake"}){
                        val appearance=art.namedAppearance(body,"r88-source","Synthetic source")
                        for(pose in listOf("idle","cling","cheer","sad","sit","sleep")){
                            val a=art.paintAppearance(appearance,pose,"book",0)
                            val b=art.paintAppearance(appearance,pose,"book",2875)
                            assertEquals("phase-invariant painter output "+body+"/"+pose,a,b)
                        }
                    }
                    val snake=art.namedAppearance("snake","r88-snake","Synthetic snake")
                    assertNotEquals(art.paintAppearance(snake,"cheer","book",0),art.paintAppearance(snake,"cheer","book",125))
                    checkpoint("R88_NATIVE_PAINTER_SOURCE_CONTRACT_OK")
                    checkpoint("R88_NATIVE_ROOM_PERF_PROFILE_OK")
                    return@with
                }
                send(0)
                val windowSample=if(localTracks)RestHomeWindowFrameSample(inst) else null
                gate.get()!!.countDown()
                state(label,"shortMotion=master")
                val frames=linkedSetOf<String>()
                if(!localTracks){repeat(5){frames.add(shot());SystemClock.sleep(125)}}else try{
                    val plan=art.plan("living",saved)
                    val modelPaint=plan.layers.single{it.actor?.role=="model"}
                    val humanPaint=plan.layers.single{it.actor?.role=="human"}
                    val bounds=android.graphics.Rect(await(label,true).visibleBounds)
                    val scale=bounds.width()/plan.width
                    fun area(p:RestHomeArtwork.PaintLayer)=android.graphics.Rect(
                        kotlin.math.floor(p.x*scale).toInt().coerceIn(0,bounds.width()),
                        kotlin.math.floor(p.y*scale).toInt().coerceIn(0,bounds.height()),
                        kotlin.math.ceil((p.x+p.width)*scale).toInt().coerceIn(0,bounds.width()),
                        kotlin.math.ceil((p.y+p.height)*scale).toInt().coerceIn(0,bounds.height()))
                    val modelArea=area(modelPaint);val humanArea=area(humanPaint)
                    assertFalse("independent actors have nonintersecting source areas",android.graphics.Rect.intersects(modelArea,humanArea))
                    fun pixels():IntArray{
                        val screen=requireNotNull(inst.uiAutomation.takeScreenshot())
                        return IntArray(bounds.width()*bounds.height()).also{try{screen.getPixels(it,0,bounds.width(),bounds.left,bounds.top,bounds.width(),bounds.height())}finally{screen.recycle()}}
                    }
                    fun digest(pixels:IntArray,region:android.graphics.Rect):String{
                        val bytes=java.nio.ByteBuffer.allocate(region.width()*region.height()*4)
                        for(y in region.top until region.bottom)for(x in region.left until region.right)bytes.putInt(pixels[y*bounds.width()+x])
                        return java.security.MessageDigest.getInstance("SHA-256").digest(bytes.array()).joinToString(""){"%02x".format(it)}
                    }
                    val samples=linkedSetOf<Int>();val humans=linkedSetOf<String>()
                    repeat(5){
                        val fields=stateOf(label,freshRoot()).orEmpty().split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
                        assertEquals("master",fields["shortMotion"]);assertEquals("penguin",fields["modelBody"])
                        assertEquals("book",fields["behaviorProp"])
                        assertEquals(bounds.width(),fields.getValue("canvasWidth").toInt())
                        assertEquals(bounds.height(),fields.getValue("canvasHeight").toInt())
                        val ms=fields.getValue("motionSampleMs").toInt();assertTrue(ms in 0..2875&&ms%125==0);samples.add(ms)
                        assertTrue(fields.getValue("liveCacheBytes").toLong() in 1..(48L*1024*1024))
                        val data=pixels()
                        frames.add(digest(data,modelArea));humans.add(digest(data,humanArea))
                        SystemClock.sleep(125)
                    }
                    assertTrue("actual new penguin room sampled phases",samples.size>=3)
                    assertEquals("actual human region stays pixel identical",1,humans.size)
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_local_track","room=living;body=penguin;phases="+samples.joinToString(",")+";modelDistinct="+frames.size+";humanDistinct="+humans.size+";bounds="+bounds.flattenToString())})
                    val fields=stateOf(label,freshRoot()).orEmpty().split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_frame_metrics","scenario=r85_local_room;"+fields.filterKeys{it in setOf("hits","misses","elapsedMs","canvasWidth","canvasHeight","cacheBytes","liveCacheBytes","rasterPixels")}.entries.joinToString(";"){it.key+"="+it.value})})
                }finally{
                    if(windowSample!=null){windowSample.close();inst.sendStatus(2,android.os.Bundle().apply{putString("coast_window_metrics","scenario=r85_local_room;"+windowSample.summary())})}
                }
                assertTrue("actual composed room distinct motion frames",frames.size>=3)
                if(localTracks)checkpoint("R85_NATIVE_LOCAL_ROOM_PIXELS_OK")
                state(label,"behaviorPose=sit;behaviorProp=book;shortMotion=none")
                val persistent=shot();settled(0)
                assertEquals("stop",cache.history(cid)!!.turns.last().assistant.variantsByUserVariant["0"]!!.last().finishReason)
                checkpoint("R80_NATIVE_ORDINARY_MOTION_OK")
                SystemClock.sleep(300)
                send(1);gate.get()!!.countDown();settled(1)
                state(label,"behaviorPose=sit;behaviorProp=book;shortMotion=none");assertEquals(persistent,shot())
                SystemClock.sleep(3100)
                device.executeShellCommand("settings put global animator_duration_scale 0")
                awaitCondition("actual_reduced_motion_setting"){!android.animation.ValueAnimator.areAnimatorsEnabled()}
                send(2);gate.get()!!.countDown()
                state(label,"shortMotion=reduced")
                val reduced=shot();SystemClock.sleep(250);assertEquals(reduced,shot())
                val closedBefore=RestHomeRenderCache.closedPages.get()
                device.pressHome()
                if(localTracks)awaitCondition("actual_room_background_cache_closed"){RestHomeRenderCache.closedPages.get()>closedBefore}
                SystemClock.sleep(500)
                context.startActivity(Intent(launch).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                state(label,"behaviorPose=sit;behaviorProp=book;shortMotion=none");assertEquals(persistent,shot());settled(2)
                checkpoint("R80_NATIVE_REDUCED_BACKGROUND_OK")
                device.executeShellCommand("settings put global animator_duration_scale 1")
                SystemClock.sleep(3100)
                send(3);actualTaggedClick("rest_home_room_study");gate.get()!!.countDown();settled(3)
                state("休憩箱画面 study","shortMotion=none")
                actualTaggedClick("rest_home_room_living");state(label,"behaviorPose=idle;behaviorProp=none;shortMotion=none")
                assertEquals(12,calls.get());assertNull(fixtureError.get());assertEquals(saved,runBlocking{store.read()})
                checkpoint("R80_NATIVE_ROOM_SWITCH_NO_REPLAY_OK")
                if(localTracks)checkpoint("R85_NATIVE_LOCAL_ROOM_LIFECYCLE_OK")
            }finally{
                gate.get()?.countDown()
                if(priorScale=="null")device.executeShellCommand("settings delete global animator_duration_scale")else device.executeShellCommand("settings put global animator_duration_scale "+priorScale)
            }
        }
    }
    @Test fun actualRoomWardrobeThemeGeometry()=checkRoomWardrobeThemeGeometry(false)
    @Test fun actualRemainingRoomWardrobeThemeGeometry()=checkRoomWardrobeThemeGeometry(true)
    @Test fun actualRemainingRoomWardrobeLandscapeGeometry()=checkRoomWardrobeThemeGeometry(true,landscapeOnly=true)
    private fun checkRoomWardrobeThemeGeometry(remainingOnly:Boolean,landscapeOnly:Boolean=false){
        with(Fixture()){
            assertFresh()
            val saved=seedHousehold()
            val themes=com.elementeracoast.app.ui.theme.CoastThemePreset.entries
            fun safeArea():android.graphics.Rect{
                val activity=requireNotNull(resumedCoastActivity(inst))
                var safe=android.graphics.Rect()
                inst.runOnMainSync{
                    val outer=activity.windowManager.currentWindowMetrics.bounds
                    val insets=requireNotNull(activity.window.decorView.rootWindowInsets)
                        .getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                    safe=android.graphics.Rect(outer.left+insets.left,outer.top+insets.top,outer.right-insets.right,outer.bottom-insets.bottom)
                }
                assertTrue(safe.width()>0&&safe.height()>0);return safe
            }
            fun readBounds(label:String):android.graphics.Rect=await(label,true).visibleBounds
            fun selectTheme(theme:com.elementeracoast.app.ui.theme.CoastThemePreset){
                val launch=requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
                context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                await("打开侧边栏",true).click()
                actualTaggedClick("coast_drawer_appearance")
                val target="coast_theme_"+theme.name
                val listTag="coast_theme_options"
                awaitCondition("theme_actual_options"){findNode(listTag,freshRoot())?.isScrollable==true}
                // Use the same active-window accessibility tree for both the
                // scroll container and its actual visible theme options.
                fun visibleRange(root:android.view.accessibility.AccessibilityNodeInfo?):String{
                    val list=findNode(listTag,root)?:return ""
                    val bounds=android.graphics.Rect().also(list::getBoundsInScreen)
                    return themes.mapNotNull{p->
                        val node=findNode("coast_theme_"+p.name,root)?:return@mapNotNull null
                        val r=android.graphics.Rect().also(node::getBoundsInScreen)
                        if(node.isVisibleToUser&&r.intersect(bounds))p.name+":"+r.flattenToString() else null
                    }.joinToString("|")
                }
                fun targetVisible(root:android.view.accessibility.AccessibilityNodeInfo?):Boolean{
                    val list=findNode(listTag,root)?:return false
                    val node=findNode(target,root)?:return false
                    val bounds=android.graphics.Rect().also(list::getBoundsInScreen)
                    val r=android.graphics.Rect().also(node::getBoundsInScreen)
                    return node.isVisibleToUser&&node.isEnabled&&node.isClickable&&r.intersect(bounds)&&r.height()>=48
                }
                var reached=false
                for(attempt in 0..themes.size+1){
                    val root=freshRoot()
                    if(targetVisible(root)){reached=true;break}
                    val list=requireNotNull(findNode(listTag,root))
                    val before=visibleRange(root)
                    val forward=android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    val backward=android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    val targetNode=findNode(target,root)
                    val bounds=android.graphics.Rect().also(list::getBoundsInScreen)
                    val targetBounds=targetNode?.let{android.graphics.Rect().also(it::getBoundsInScreen)}
                    val direction=if(targetBounds!=null&&targetBounds.top<bounds.top)backward else forward
                    if(list.actionList.none{it.id==direction}){diagnostic("theme_seek_boundary");error("control_missing: "+target+" range="+before)}
                    val accepted=list.performAction(direction)
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_scroll","theme="+theme.name+" action="+direction+" accepted="+accepted+" before="+before)})
                    assertTrue("actual theme list scroll",accepted)
                    awaitCondition("theme_seek_progress"){val next=freshRoot();targetVisible(next)||visibleRange(next).let{it.isNotEmpty()&&it!=before}}
                }
                assertTrue("actual visible theme target "+theme.name,reached||targetVisible(freshRoot()))
                actualTaggedClick(target,"coast_theme_options")
                awaitCondition("theme_selected_"+theme.name){findNode(target,freshRoot())?.stateDescription?.toString()=="selected"}
                // The side drawer opens the existing appearance modal, not
                // a navigation-stack destination. Drive its actual advertised
                // dismiss control instead of treating system Back's return as proof.
                val dismiss=android.view.accessibility.AccessibilityNodeInfo.ACTION_DISMISS
                val click=android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
                val candidates=mutableListOf<Pair<android.view.accessibility.AccessibilityNodeInfo,Int>>()
                fun collect(node:android.view.accessibility.AccessibilityNodeInfo?){
                    if(node==null)return
                    if(node.isVisibleToUser&&node.isEnabled){
                        if(node.actionList.any{it.id==dismiss})candidates.add(node to dismiss)
                        else if(node.contentDescription?.toString() in setOf("Close sheet","关闭工作表","关闭面板")&&node.actionList.any{it.id==click})candidates.add(node to click)
                    }
                    for(i in 0 until node.childCount)collect(node.getChild(i))
                }
                collect(freshRoot())
                val actual=candidates.filter{it.second==dismiss}.singleOrNull()
                    ?:candidates.filter{it.second==click}.singleOrNull()
                if(actual==null){diagnostic("theme_dismiss_control_missing");error("control_missing: appearance sheet dismiss")}
                val (node,action)=actual
                val bounds=android.graphics.Rect().also(node::getBoundsInScreen)
                assertTrue("real visible appearance dismiss control",bounds.width()>0&&bounds.height()>0)
                val accepted=node.performAction(action)
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_navigation","theme_dismiss action="+action+" accepted="+accepted+" bounds="+bounds.flattenToString())})
                assertTrue("actual appearance dismiss accepted",accepted)
                awaitCondition("theme_returned_to_chat_home"){
                    findNode("coast_theme_options",freshRoot())==null&&device.hasObject(By.desc("打开侧边栏").enabled(true))
                }
                await("打开侧边栏",true)
            }
            fun openDrawerDaily(){
                val forward=android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                val backward=android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                val click=android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
                fun list(root:android.view.accessibility.AccessibilityNodeInfo?):android.view.accessibility.AccessibilityNodeInfo?{
                    val footer=findNode("coast_drawer_appearance",root)?:return null
                    val foot=android.graphics.Rect().also(footer::getBoundsInScreen)
                    val found=mutableListOf<android.view.accessibility.AccessibilityNodeInfo>()
                    fun visit(n:android.view.accessibility.AccessibilityNodeInfo?){
                        if(n==null)return
                        val b=android.graphics.Rect().also(n::getBoundsInScreen)
                        if(n.isVisibleToUser&&n.isScrollable&&b.height()>0&&b.bottom<=foot.top&&b.left<foot.right&&b.right>foot.left)found.add(n)
                        for(i in 0 until n.childCount)visit(n.getChild(i))
                    }
                    // The actual lazy collection sits above the fixed appearance
                    // footer; do not assume the hidden daily row is composed.
                    visit(root)
                    return found.singleOrNull()
                }
                fun ready(root:android.view.accessibility.AccessibilityNodeInfo?):Boolean{
                    val n=findNode("coast_drawer_daily",root)?:return false
                    val l=list(root)?:return false
                    val r=android.graphics.Rect().also(n::getBoundsInScreen)
                    val b=android.graphics.Rect().also(l::getBoundsInScreen)
                    return n.isVisibleToUser&&n.isEnabled&&n.isClickable&&n.actionList.any{it.id==click}&&r.intersect(b)&&r.height()>=48
                }
                fun signature(n:android.view.accessibility.AccessibilityNodeInfo?):String{
                    if(n==null)return ""
                    val parts=mutableListOf<String>()
                    fun visit(x:android.view.accessibility.AccessibilityNodeInfo?){
                        if(x==null)return
                        if(x.isVisibleToUser){val b=android.graphics.Rect().also(x::getBoundsInScreen);parts.add(x.viewIdResourceName.orEmpty()+":"+x.text?.toString().orEmpty()+":"+b.flattenToString())}
                        for(i in 0 until x.childCount)visit(x.getChild(i))
                    }
                    visit(n);return parts.joinToString("|")
                }
                awaitCondition("drawer_actual_scroll_collection"){list(freshRoot())!=null}
                var direction=forward
                for(attempt in 0..24){
                    val root=freshRoot()
                    if(ready(root)){actualTaggedClick("coast_drawer_daily");return}
                    val l=requireNotNull(list(root))
                    if(l.actionList.none{it.id==direction}){
                        if(direction==backward){diagnostic("drawer_daily_scroll_boundary");error("control_missing: coast_drawer_daily at actual scroll boundary")}
                        direction=backward
                    }
                    assertTrue("actual drawer scroll action exists",l.actionList.any{it.id==direction})
                    val before=signature(l)
                    val accepted=l.performAction(direction)
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_scroll","drawer_daily action="+direction+" accepted="+accepted)})
                    assertTrue("actual drawer scroll accepted",accepted)
                    awaitCondition("drawer_daily_scroll_progress"){val next=freshRoot();ready(next)||signature(list(next)).let{it.isNotEmpty()&&it!=before}}
                }
                diagnostic("drawer_daily_scroll_boundary");error("control_missing: coast_drawer_daily")
            }
            fun check(theme:com.elementeracoast.app.ui.theme.CoastThemePreset,geometry:String){
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_theme_geometry","attempt="+theme.name+";geometry="+geometry+";display="+device.displayWidth+"x"+device.displayHeight)})
                selectTheme(theme)
                await("打开侧边栏",true).click()
                openDrawerDaily()
                awaitCondition("theme_daily_destination_"+theme.name,90){stateOf("海岸日报入口列表",freshRoot())?.contains("page=home;phase=ready")==true}
                enterHome()
                state("休憩箱页面","theme="+theme.name+";")
                val safe=safeArea()
                fun inspectRoom(id:String):android.graphics.Rect{
                    val label="休憩箱画面 "+id
                    state(label,"actors=1")
                    val dims=art.catalog.rooms.getValue(id)
                    val page=requireNotNull(findNode("rest_home_page",freshRoot()))
                    val fields=page.stateDescription?.toString().orEmpty().split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
                    val width=fields.getValue("canvasWidth").toInt()
                    val height=fields.getValue("canvasHeight").toInt()
                    val frame=stateOf(label,freshRoot()).orEmpty().split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
                    val canvas=readBounds(label)
                    val pageBounds=android.graphics.Rect().also(page::getBoundsInScreen)
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_theme_geometry","room="+id+";safe="+safe.flattenToString()+";page="+pageBounds.flattenToString()+";ax="+canvas.flattenToString()+";measured="+width+"x"+height+";viewport="+fields["viewportWidth"]+"x"+fields["viewportHeight"]+";header="+fields["headerHeight"]+";master="+dims.width+"x"+dims.height+";frameWidth="+fields["frameWidth"])})
                    assertEquals(width.toString(),fields["frameWidth"])
                    assertEquals(width.toString(),frame["canvasWidth"]);assertEquals(height.toString(),frame["canvasHeight"])
                    assertTrue("actual scene inside system safe area",safe.contains(canvas))
                    assertTrue("actual scene fully inside scroll viewport",pageBounds.contains(canvas))
                    assertEquals("actual measured canvas not horizontally clipped",width,canvas.width())
                    assertEquals("actual measured canvas not vertically clipped",height,canvas.height())
                    assertTrue("actual unscaled scene ratio",kotlin.math.abs(canvas.height()-width*dims.height/dims.width)<=2.0)
                    assertTrue("header and complete scene fit measured viewport",fields.getValue("headerHeight").toInt()+height<=fields.getValue("viewportHeight").toInt())
                    return canvas
                }
                var canvas=inspectRoom("living")
                if(landscapeOnly){
                    for(id in listOf("study","bedroom","living")){
                        actualTaggedClick("rest_home_room_"+id)
                        canvas=inspectRoom(id)
                    }
                    checkpoint("R85_NATIVE_THREE_LANDSCAPE_FRAMES_OK")
                }
                for(room in listOf("living","study","bedroom")){
                    val button=requireNotNull(findNode("rest_home_room_"+room,freshRoot()))
                    assertTrue(button.isEnabled&&button.isClickable&&button.isVisibleToUser)
                    assertTrue(safe.contains(android.graphics.Rect().also(button::getBoundsInScreen)))
                }
                await("动物形象").click()
                state("衣帽间预览","ready:wolf:idle")
                state("衣帽间预览","theme="+theme.name+";")
                val preview=readBounds("衣帽间预览")
                val initial=stateOf("衣帽间预览",freshRoot()).orEmpty()
                assertTrue(initial.contains(";width="+preview.width()+";height="+preview.height()+";"))
                assertTrue(safe.contains(preview))
                val options=requireNotNull(findNode("rest_wardrobe_options",freshRoot()))
                val listBounds=android.graphics.Rect().also(options::getBoundsInScreen)
                assertTrue("actual options viewport reachable",options.isVisibleToUser&&listBounds.width()>0&&listBounds.height()>0&&safe.contains(listBounds))
                assertFalse(android.graphics.Rect.intersects(preview,listBounds))
                for(panel in listOf("配色" to "palette","配饰" to "accessory")){
                    await(panel.first).click()
                    state("衣帽间选项","panel="+panel.second+";")
                    assertEquals(preview,readBounds("衣帽间预览"))
                    val list=requireNotNull(findNode("rest_wardrobe_options",freshRoot()))
                    assertTrue(list.isVisibleToUser&&list.isScrollable)
                }
                // Inspect the actual tagged Compose Button, not its text child.
                val tree=freshRoot()
                val click=android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
                for(tag in listOf("rest_wardrobe_cancel","rest_wardrobe_save")){
                    val node=requireNotNull(findNode(tag,tree)){"missing real footer button "+tag}
                    val raw=android.graphics.Rect().also(node::getBoundsInScreen)
                    val visible=device.findObject(By.res(tag))?.visibleBounds
                    val acts=node.actionList.map{it.id}
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_theme_geometry","footer="+tag+";theme="+theme.name+";safe="+safe.flattenToString()+";raw="+raw.flattenToString()+";visible="+visible?.flattenToString()+";enabled="+node.isEnabled+";clickable="+node.isClickable+";actions="+acts)})
                    assertTrue("enabled clickable real footer "+tag,node.isEnabled&&node.isClickable&&node.isVisibleToUser&&click in acts)
                    assertTrue("whole footer in safe area "+tag,visible!=null&&!raw.isEmpty&&safe.contains(raw)&&raw==visible)
                    assertFalse("footer must not overlap options "+tag,android.graphics.Rect.intersects(raw,listBounds))
                    assertFalse("footer must not overlap preview "+tag,android.graphics.Rect.intersects(raw,preview))
                }
                actualTaggedClick("rest_wardrobe_cancel")
                state("休憩箱页面","theme="+theme.name+";")
                assertEquals(saved,runBlocking{store.read()})
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_theme_geometry","theme="+theme.name+";geometry="+geometry+";safe="+safe.flattenToString()+";canvas="+canvas.flattenToString()+";preview="+preview.flattenToString()+";options="+listBounds.flattenToString())})
            }
            val priorAuto=device.executeShellCommand("settings get system accelerometer_rotation").trim()
            val priorRotation=device.executeShellCommand("settings get system user_rotation").trim()
            val priorOverride=Regex("Override size: ([0-9]+x[0-9]+)").find(device.executeShellCommand("wm size"))?.groupValues?.get(1)
            fun actualLandscape(report:Boolean=false):Boolean{
                val activity=resumedCoastActivity(inst)?:return false
                var orientation=0;var rotation=-1;var bounds=android.graphics.Rect();var decorWidth=0;var decorHeight=0
                inst.runOnMainSync{
                    orientation=activity.resources.configuration.orientation
                    rotation=activity.display?.rotation?:-1
                    bounds=android.graphics.Rect(activity.windowManager.currentWindowMetrics.bounds)
                    decorWidth=activity.window.decorView.width;decorHeight=activity.window.decorView.height
                }
                if(report)inst.sendStatus(2,android.os.Bundle().apply{putString("coast_theme_geometry","rotation="+rotation+";orientation="+orientation+";window="+bounds.flattenToString()+";decor="+decorWidth+"x"+decorHeight+";device="+device.displayWidth+"x"+device.displayHeight)})
                return orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE&&rotation in setOf(android.view.Surface.ROTATION_90,android.view.Surface.ROTATION_270)&&bounds.width()>bounds.height()&&decorWidth>decorHeight&&device.displayWidth>device.displayHeight
            }
            try{
                // Every preset is actually selected through the Coast theme UI.
                // R76 already proved these exact three portrait geometries.
                if(!landscapeOnly){
                for(theme in if(remainingOnly)themes.filter{it.name in setOf("PurpleDreamTide","CreamPaper","Tundra","Automatic","Orbit")} else themes.toList())check(theme,"portrait720x1280")
                device.executeShellCommand("wm size 640x1280")
                awaitCondition("actual_narrow"){device.displayWidth==640&&device.displayHeight==1280}
                check(com.elementeracoast.app.ui.theme.CoastThemePreset.CoastDefault,"narrow640x1280")
                device.executeShellCommand("wm size 1000x1280")
                awaitCondition("actual_wide"){device.displayWidth==1000&&device.displayHeight==1280}
                check(com.elementeracoast.app.ui.theme.CoastThemePreset.CreamPaper,"wide1000x1280")
                }
                // An isolated landscape-only run starts on the launcher;
                // its portrait policy can ignore rotation. First resume the
                // real Coast Activity, exactly as the earlier R60 device case.
                device.executeShellCommand("wm size 720x1280")
                val launch=requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
                context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                await("打开侧边栏",true)
                awaitCondition("coast_foreground_before_rotation",60){resumedCoastActivity(inst)!=null}
                actualLandscape(true)
                device.setOrientationLeft()
                try{awaitCondition("actual_landscape",60){actualLandscape()}}finally{actualLandscape(true)}
                checkpoint("R84_NATIVE_LANDSCAPE_ACTIVITY_OK")
                check(com.elementeracoast.app.ui.theme.CoastThemePreset.AuroraNight,"landscape")
                assertTrue("actual landscape retained through room and wardrobe",actualLandscape(true))
            }finally{
                device.setOrientationNatural()
                device.executeShellCommand("wm size "+(priorOverride?:"reset"))
                device.unfreezeRotation()
                for((key,value) in listOf("user_rotation" to priorRotation,"accelerometer_rotation" to priorAuto)){
                    if(value=="null")device.executeShellCommand("settings delete system "+key)
                    else if(value.matches(Regex("[0-3]")))device.executeShellCommand("settings put system "+key+" "+value)
                }
            }
            assertEquals(saved,runBlocking{store.read()})
            assertNull(com.elementeracoast.app.core.local.LocalRestJournal(NativeWorkspace.persistence(context)).archive())
            checkpoint(if(landscapeOnly)"R82_NATIVE_LANDSCAPE_THEME_GEOMETRY_OK" else if(remainingOnly)"R77_NATIVE_REMAINING_THEME_GEOMETRY_OK" else "R76_NATIVE_THEME_GEOMETRY_OK")
        }
    }

    @Test fun actualStoatCommonPrimitivePhase(){
        with(Fixture()){
            assertFresh()
            val a=art.namedAppearance("stoat","r86-model","Synthetic model")
            val source=art.source("creatures/stoat.svg")
            val digest=java.security.MessageDigest.getInstance("SHA-1")
            val bytes=source.encodeToByteArray()
            digest.update("blob ${bytes.size}\u0000".encodeToByteArray());digest.update(bytes)
            assertEquals("75454e91ce9488c6ad4c7438b317331c622a6fb1",digest.digest().joinToString(""){"%02x".format(it)})
            // Independent actual Chromium computed local matrices recorded
            // in R85 from the same original pawR and the same six phases.
            val expected=listOf(
                125 to listOf(.987013,2.532470,-9.480520),
                250 to listOf(.929064,13.832500,-7.162570),
                375 to listOf(.809115,37.222600,-2.364600),
                500 to listOf(.881702,23.068100,-5.268080),
                625 to listOf(.971563,5.545310,-8.862500),
                750 to listOf(.998194,.352209,-9.927750))
            fun parse(s:String)=javax.xml.parsers.DocumentBuilderFactory.newInstance().apply{isNamespaceAware=true}.newDocumentBuilder().parse(s.byteInputStream())
            fun node(doc:org.w3c.dom.Document,id:String):org.w3c.dom.Element{
                val all=doc.getElementsByTagName("*")
                return (0 until all.length).map{all.item(it) as org.w3c.dom.Element}.single{it.getAttribute("id")==id}
            }
            fun serialize(doc:org.w3c.dom.Document)=java.io.StringWriter().also{javax.xml.transform.TransformerFactory.newInstance().newTransformer().transform(javax.xml.transform.dom.DOMSource(doc),javax.xml.transform.stream.StreamResult(it))}.toString()
            val view=art.bodies.getValue(a.bodyId).getValue("viewBox").jsonPrimitive.content.trim().split(Regex("""\s+""")).map(String::toDouble)
            val w=view[2].roundToInt();val h=view[3].roundToInt()
            fun prepared(ms:Int)=parse(NativeRaster.prepare(art.paintAppearance(a,"cheer","book",ms),"whole",w,h,motionMillis=ms))
            val original=node(parse(source),"pawR").getAttribute("transform")
            assertEquals("translate(39 -2) scale(.8)",original)
            val prior=NativeRaster.draw(art.paintAppearance(a,"sit","book"),"whole",w,h)
            try{
                val distinct=linkedSetOf<String>()
                for((ms,reference) in expected){
                    val doc=prepared(ms)
                    val paw=node(doc,"pawR")
                    val transform=paw.getAttribute("transform")
                    val funcs=Regex("""([A-Za-z]+)\(([^)]*)\)""").findAll(transform).toList()
                    assertTrue("real prepared paw affine transform",funcs.isNotEmpty())
                    var sx=1.0;var sy=1.0;var tx=0.0;var ty=0.0
                    for(f in funcs){
                        val args=f.groupValues[2].trim().split(Regex("""[,\s]+""")).map(String::toDouble)
                        when(f.groupValues[1]){
                            "translate"->{tx+=sx*args[0];ty+=sy*args.getOrElse(1){0.0}}
                            "scale"->{sx*=args[0];sy*=args.getOrElse(1){args[0]}}
                            else->error("unexpected paw transform "+f.value)
                        }
                    }
                    assertEquals(reference[0],sx,.0002);assertEquals(reference[0],sy,.0002)
                    assertEquals(reference[1],tx,.0002);assertEquals(reference[2],ty,.0002)
                    val mounts=(0 until paw.childNodes.length).mapNotNull{paw.childNodes.item(it) as? org.w3c.dom.Element}.filter{it.getAttribute("data-audit-mount")=="prop"}
                    assertEquals("one held book stays inside actual paw joint",1,mounts.size)
                    val live=NativeRaster.drawDetailed(art.paintAppearance(a,"cheer","book",ms),"whole",w,h,motionMillis=ms).bitmap
                    // Freeze just the right paw transform, retaining the
                    // same animated root, left paw, and held book geometry.
                    paw.setAttribute("transform",original)
                    val frozen=NativeRaster.draw(serialize(doc),"whole",w,h)
                    try{
                        assertFalse("actual held paw local raster differs at "+ms,live.sameAs(frozen))
                        val pixels=IntArray(w*h);live.getPixels(pixels,0,w,0,0,w,h)
                        val buf=java.nio.ByteBuffer.allocate(pixels.size*4);buf.asIntBuffer().put(pixels)
                        distinct.add(java.security.MessageDigest.getInstance("SHA-256").digest(buf.array()).joinToString(""){"%02x".format(it)})
                    }finally{live.recycle();frozen.recycle()}
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_local_track","stoat/pawR;ms="+ms+";scale="+sx+";tx="+tx+";ty="+ty+";reference="+reference.joinToString(",")+";held=book;pixels=different")})
                }
                assertTrue("actual sampled raster diversity",distinct.size>=3)
                val restored=NativeRaster.draw(art.paintAppearance(a,"sit","book"),"whole",w,h)
                try{assertTrue("exact original held-pose restoration",prior.sameAs(restored))}finally{restored.recycle()}
                assertNull(runBlocking{store.read()})
                checkpoint("R86_NATIVE_STOAT_PHASE_PIXELS_OK")
            }finally{prior.recycle()}
        }
    }

    @Test fun actualAuthoredLocalMotionTracks(){
        with(Fixture()){
            assertFresh()
            val human=art.namedAppearance("cat","r84-human","Synthetic human")
            fun parse(s:String)=javax.xml.parsers.DocumentBuilderFactory.newInstance().apply{isNamespaceAware=true}.newDocumentBuilder().parse(s.byteInputStream())
            fun node(doc:org.w3c.dom.Document,id:String):org.w3c.dom.Element{
                val all=doc.getElementsByTagName("*")
                return (0 until all.length).map{all.item(it) as org.w3c.dom.Element}.single{it.getAttribute("id")==id}
            }
            fun serialize(doc:org.w3c.dom.Document)=java.io.StringWriter().also{javax.xml.transform.TransformerFactory.newInstance().newTransformer().transform(javax.xml.transform.dom.DOMSource(doc),javax.xml.transform.stream.StreamResult(it))}.toString()
            fun render(a:RestHomeContract.Appearance,pose:String,prop:String?,ms:Int?=null):android.graphics.Bitmap{
                val view=art.bodies.getValue(a.bodyId).getValue("viewBox").jsonPrimitive.content.trim().split(Regex("""\s+""")).map(String::toDouble)
                return NativeRaster.drawDetailed(art.paintAppearance(a,pose,prop,ms),"whole",view[2].roundToInt(),view[3].roundToInt(),motionMillis=ms).bitmap
            }
            val h0=render(human,"idle",null)
            try{
                data class Track(val body:String,val pose:String,val prop:String?,val id:String,val attr:String,val first:Int,val last:Int)
                val cases=listOf(
                    Track("penguin","cheer","book","wingL","transform",0,125),
                    Track("penguin","cheer","book","pawR","transform",0,125),
                    Track("penguin","cheer","book","stars","opacity",0,1375),
                    Track("wolf","idle","book","eyes","transform",0,2250),
                    Track("wolf","idle","book","earL","transform",0,1125),
                    Track("wolf","idle","book","tail","transform",0,1125),
                    Track("wolf","cheer","book","pawR","transform",0,375),
                    Track("wolf","sad",null,"tear","opacity",0,1125),
                    Track("snake","sleep",null,"z1","opacity",0,1750),
                    Track("snake","sleep",null,"z2","transform",1250,3000),
                    Track("snake","cling",null,"tongue","transform",0,625)
                )
                for(c in cases){
                    val a=art.namedAppearance(c.body,"r84-model","Synthetic model")
                    val view=art.bodies.getValue(c.body).getValue("viewBox").jsonPrimitive.content.trim().split(Regex("""\s+""")).map(String::toDouble)
                    val w=view[2].roundToInt();val h=view[3].roundToInt()
                    fun prepared(ms:Int)=parse(NativeRaster.prepare(art.paintAppearance(a,c.pose,c.prop,ms),"whole",w,h,motionMillis=ms))
                    val first=prepared(c.first);val last=prepared(c.last)
                    val left=node(first,c.id);val right=node(last,c.id)
                    val v0=left.getAttribute(c.attr);val v1=right.getAttribute(c.attr)
                    assertTrue("actual local track changed "+c.body+"/"+c.id,v0.isNotBlank()&&v1.isNotBlank()&&v0!=v1)
                    if(c.body=="penguin"&&c.id=="pawR"){
                        val children=right.childNodes
                        assertTrue("held book follows actual right wing joint",(0 until children.length).mapNotNull{children.item(it) as? org.w3c.dom.Element}.any{it.getAttribute("data-audit-mount")=="prop"})
                    }
                    if(c.id=="eyes"){
                        assertTrue("wolf authored eye bounds center",v1.startsWith("translate(160.0 132.0)"))
                    }
                    // Positive control: only this local property is frozen at
                    // the earlier value. All other transforms, including root
                    // and tail paths, remain byte-identical in both rasters.
                    val live=render(a,c.pose,c.prop,c.last)
                    right.setAttribute(c.attr,v0)
                    val control=NativeRaster.draw(serialize(last),"whole",w,h)
                    try{assertFalse("local track contributes actual pixels "+c.body+"/"+c.id,live.sameAs(control))}
                    finally{live.recycle();control.recycle()}
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_local_track",c.body+"/"+c.pose+"/"+c.id+"/"+c.attr+";from="+v0+";to="+v1+";pixels=different")})
                }
                // Verify exact phase, default fill, and independent property
                // sampling on the authored CSS, not an invented curve.
                val snake=art.source("creatures/snake.svg")
                val wolf=art.source("creatures/wolf.svg")
                val s=RestHomeMasterMotion.Tracks(snake)
                val k=RestHomeMasterMotion.Tracks(wolf)
                assertNull(s.sample("dream 3.6s infinite","1.2s",null,null,1000))
                assertEquals(.85,requireNotNull(s.sample("dream 3.6s infinite","1.2s",null,null,3000)).opacity!!,1e-8)
                assertEquals("scaleY(.07)",k.sample("blink 5s infinite",null,null,null,2300)?.transform)
                assertEquals("translateY(-10px)",k.sample("raise .4s infinite alternate-reverse",null,null,null,0)?.transform)
                assertEquals("none",k.sample("raise .4s infinite alternate-reverse",null,null,null,400)?.transform)
                // Static restoration remains the exact same original-derived
                // raster; transient sampling must never mutate the asset or
                // independent human. Check both held and non-held originals.
                for(body in listOf("penguin","wolf","snake")){
                    val a=art.namedAppearance(body,"r84-model","Synthetic model")
                    val before=render(a,"sit","book")
                    try{
                        val frames=(0..4).map{render(a,"cheer","book",it*125)}
                        try{assertTrue("actual consecutive raster frames "+body,frames.zipWithNext().all{(a,b)->!a.sameAs(b)})}
                        finally{frames.forEach{it.recycle()}}
                        val restored=render(a,"sit","book")
                        try{assertTrue("exact original held image restoration "+body,before.sameAs(restored))}
                        finally{restored.recycle()}
                    }finally{before.recycle()}
                }
                val h1=render(human,"idle",null)
                try{assertTrue("independent static human unchanged",h0.sameAs(h1))}finally{h1.recycle()}
                // All 16 original bodies and six declared poses consume
                // their existing active tracks at a nonzero sampled frame.
                for(body in art.bodies.keys){
                    val a=art.namedAppearance(body,"r84-matrix","Synthetic model")
                    for(pose in listOf("idle","cling","cheer","sad","sit","sleep")){
                        val raw=art.paintAppearance(a,pose,motionMillis=125)
                        val cooked=NativeRaster.prepare(raw,"whole",320,320,motionMillis=125)
                        assertFalse("no executable SVG animation "+body+"/"+pose,cooked.contains("<animate"))
                    }
                }
                assertNull(runBlocking{store.read()})
                checkpoint("R84_NATIVE_LOCAL_TRACKS_OK")
            }finally{h0.recycle()}
        }
    }

    @Test fun actualAllCreatureRasterMatrix(){
        with(Fixture()){
            assertFresh()
            val H=RestHomeContract
            val actions=art.document("creatures/index.json").getValue("actions").jsonArray.map{it.jsonPrimitive.content}
            assertEquals(listOf("idle","cling","cheer","sad","sit","sleep"),actions)
            assertEquals(16,art.bodies.size)
            var rendered=0
            fun rawRaster(svg:String,w:Int,h:Int,label:String):String{
                val bitmap=NativeRaster.draw(svg,"whole",w,h)
                try{
                    assertEquals(w,bitmap.width);assertEquals(h,bitmap.height)
                    val pixels=IntArray(w*h);bitmap.getPixels(pixels,0,w,0,0,w,h)
                    assertTrue("nonempty authored raster "+label,pixels.count{(it ushr 24)>16}>pixels.size/50)
                    assertTrue("not opaque blank "+label,pixels.any{(it ushr 24)==0})
                    val md=java.security.MessageDigest.getInstance("SHA-256")
                    val bytes=java.nio.ByteBuffer.allocate(pixels.size*4)
                    bytes.asIntBuffer().put(pixels);md.update(bytes.array())
                    rendered++
                    return md.digest().joinToString(""){"%02x".format(it)}
                }finally{bitmap.recycle()}
            }
            fun raster(a:RestHomeContract.Appearance,pose:String,prop:String?=null,layer:RestHomeArtwork.PaintLayer?=null):String{
                val b=art.bodies.getValue(a.bodyId)
                val view=b.getValue("viewBox").jsonPrimitive.content.trim().split(Regex("\\s+")).map(String::toDouble)
                return rawRaster(if(layer!=null)art.paint(layer)else art.paintAppearance(a,pose,prop),view[2].roundToInt(),view[3].roundToInt(),a.bodyId+"/"+pose)
            }
            // Independent original workshop mount; the product painter is not
            // called to construct the reference. Pin the approved Git blobs.
            val approved=mapOf("creatures/lion.svg" to "1c6b64a73d9d9b7d67fe8007262b5d0cfbff9dad","creatures/index.json" to "d454617a6d316e33217a698278b8749d6af4a191","creatures/appearance.json" to "b3c77822c9b6422427fade761fb56017a579074b","accessories/index.json" to "e8a677f926fb2504899b304cfa1c6268cd30f898")
            for((path,sha) in approved){
                val bytes=art.source(path).encodeToByteArray()
                val md=java.security.MessageDigest.getInstance("SHA-1")
                md.update(("blob "+bytes.size+"\u0000").encodeToByteArray());md.update(bytes)
                assertEquals("approved workshop "+path,sha,md.digest().joinToString(""){"%02x".format(it)})
            }
            val lion=art.namedAppearance("lion","r76-lion","Synthetic lion")
            val config=art.bodies.getValue("lion").getValue("config").jsonObject
            val definition=art.definitions.getValue("lion").jsonObject
            fun parseSvg(raw:String)=javax.xml.parsers.DocumentBuilderFactory.newInstance().apply{isNamespaceAware=true;isExpandEntityReferences=false}.newDocumentBuilder().parse(raw.byteInputStream())
            fun serialize(doc:org.w3c.dom.Document)=java.io.StringWriter().also{javax.xml.transform.TransformerFactory.newInstance().newTransformer().transform(javax.xml.transform.dom.DOMSource(doc),javax.xml.transform.stream.StreamResult(it))}.toString()
            fun byId(doc:org.w3c.dom.Document,id:String):org.w3c.dom.Element{
                val all=doc.getElementsByTagName("*")
                return (0 until all.length).map{all.item(it) as org.w3c.dom.Element}.single{it.getAttribute("id")==id}
            }
            fun originalLion(pose:String,bow:Boolean,hideMane:Boolean=false):String{
                val doc=parseSvg(art.source("creatures/lion.svg"))
                val ns="http://www.w3.org/2000/svg"
                val scene=byId(doc,"scene");val head=byId(doc,config.getValue("head").jsonPrimitive.content)
                val pet=byId(doc,config.getValue("pet").jsonPrimitive.content)
                val palette=definition.getValue("defaultPalette").jsonPrimitive.content
                scene.setAttribute("class","$pose $palette")
                scene.setAttribute("style",scene.getAttribute("style").trimEnd(';')+";"+definition.getValue("palettes").jsonObject.getValue(palette).jsonObject.entries.joinToString(";"){"--"+it.key+":"+it.value.jsonPrimitive.content})
                if(bow){
                    val anchor=config.getValue("neck").jsonArray
                    val g=doc.createElementNS(ns,"g")
                    g.setAttribute("fill","#345678")
                    g.setAttribute("transform","translate("+anchor[0].jsonPrimitive.content+" "+anchor[1].jsonPrimitive.content+") scale("+anchor[3].jsonPrimitive.content+")")
                    val markup=art.accessories.getValue("neck").jsonObject.getValue("bow").jsonPrimitive.content
                    val parsed=parseSvg("<svg xmlns=\"$ns\">$markup</svg>").documentElement
                    for(i in 0 until parsed.childNodes.length)if(parsed.childNodes.item(i) is org.w3c.dom.Element)g.appendChild(doc.importNode(parsed.childNodes.item(i),true))
                    pet.insertBefore(g,if(head.parentNode===pet)head else head.parentNode)
                }
                if(hideMane)byId(doc,"mane").setAttribute("display","none")
                return rawRaster(serialize(doc),320,270,"approved lion "+pose+"/"+bow+"/"+hideMane)
            }
            val originalSad=originalLion("sad",false)
            val originalSadBow=originalLion("sad",true)
            assertEquals("original sad bow occluded",originalSad,originalSadBow)
            assertNotEquals("original idle bow visible",originalLion("idle",false),originalLion("idle",true))
            assertNotEquals("original bow exposed without mane (test only)",originalLion("sad",false,true),originalLion("sad",true,true))
            assertEquals(originalSad,raster(lion,"sad"))
            assertEquals(originalSadBow,raster(lion.copy(neck="bow",neckColor="#345678"),"sad"))
            val mountDoc=parseSvg(art.paintAppearance(lion.copy(neck="bow",neckColor="#345678"),"sad"))
            val nodes=mountDoc.getElementsByTagName("*")
            val mount=(0 until nodes.length).map{nodes.item(it) as org.w3c.dom.Element}.single{it.getAttribute("data-audit-mount")=="neck"}
            assertEquals("pet",(mount.parentNode as org.w3c.dom.Element).getAttribute("id"))
            assertEquals("translate(160.0 176.0) scale(0.86)",mount.getAttribute("transform"))
            assertTrue(mount.nextSibling===byId(mountDoc,"headTilt").parentNode)
            assertEquals(2,(0 until mount.childNodes.length).count{mount.childNodes.item(it) is org.w3c.dom.Element})
            checkpoint("R76_NATIVE_APPROVED_LION_OCCLUSION_OK")
            val props=art.propCatalog.getValue("props").jsonArray.map{it.jsonObject.getValue("id").jsonPrimitive.content}
            val mounts=art.propCatalog.getValue("mounts").jsonObject
            assertEquals(5,props.size);assertEquals(art.bodies.keys,mounts.keys)
            var held=0
            val failures=mutableListOf<String>()
            for((id,body) in art.catalog.bodies){
                try{
                val base=art.namedAppearance(id,"r74-base","Synthetic base")
                val start=rendered
                val poses=actions.associateWith{raster(base,it)}
                val duplicates=poses.entries.groupBy{it.value}.values.filter{it.size>1}.map{group->group.map{it.key}}
                assertTrue("distinct declared static poses "+id+" duplicate="+duplicates,duplicates.isEmpty())
                for(palette in body.palettes){
                    val a=base.copy(palette=palette)
                    val digest=raster(a,"idle")
                    if(palette!=base.palette)assertNotEquals("visible palette "+id+"/"+palette,poses.getValue("idle"),digest)
                }
                for(variant in body.variants)for(pose in actions){
                    val digest=raster(base.copy(variant=variant),pose)
                    if(variant!=base.variant)assertNotEquals("visible pattern "+id+"/"+variant+"/"+pose,poses.getValue(pose),digest)
                }
                val def=art.definitions.getValue(id).jsonObject
                for(pose in actions){
                    for(glasses in listOf("round","square","sun","mono")){
                        assertNotEquals("visible glasses "+id+"/"+pose+"/"+glasses,poses.getValue(pose),raster(base.copy(glasses=glasses,glassesColor="#b53645"),pose))
                    }
                    if(body.neck)for(neck in listOf("tie","bow","scarf")){
                        val painted=raster(base.copy(neck=neck,neckColor="#345678"),pose)
                        if(id=="lion"&&pose=="sad"&&neck=="bow"){
                            assertEquals("approved original sad no bow",originalSad,poses.getValue(pose))
                            assertEquals("approved original sad mounted bow",originalSadBow,painted)
                        }else assertNotEquals("visible neck "+id+"/"+pose+"/"+neck,poses.getValue(pose),painted)
                    }
                }
                if(def["sleepHat"]?.jsonPrimitive?.content=="true")
                    assertNotEquals("visible sleep hat "+id,poses.getValue("sleep"),raster(base.copy(hat=false),"sleep"))
                if(def["horn"]?.jsonPrimitive?.content=="true")
                    assertNotEquals("visible horns "+id,poses.getValue("idle"),raster(base.copy(horn=false),"idle"))
                if(id=="lion")assertNotEquals("visible mane streaks",poses.getValue("idle"),raster(base.copy(maneStreaks=false),"idle"))
                if(id=="snake")assertNotEquals("visible tongue",poses.getValue("idle"),raster(base.copy(tongue=false),"idle"))
                val capable=mounts.getValue(id) is kotlinx.serialization.json.JsonObject
                for(prop in props){
                    for(pose in listOf("idle","cheer","sleep")){
                        val pixels=raster(base,pose,prop)
                        if(capable&&pose!="sleep"){
                            assertNotEquals("visible approved prop "+id+"/"+pose+"/"+prop,poses.getValue(pose),pixels);held++
                        }else assertEquals("unsupported/sleep hides prop "+id+"/"+pose+"/"+prop,poses.getValue(pose),pixels)
                    }
                }
                if(capable)for(pose in listOf("cling","sad","sit")){
                    assertNotEquals("visible prop "+id+"/"+pose,poses.getValue(pose),raster(base,pose,props.first()));held++
                }
                // Same body, different appearance IDs and independent colors.
                val other=base.copy(id="r74-other",name="Synthetic other",glasses="sun",glassesColor="#1d8b61")
                val otherDigest=raster(other,"idle")
                assertNotEquals(poses.getValue("idle"),otherDigest)
                val pair=H.initial(art.catalog,base,other).copy(humanEnabled=true)
                val plan=art.plan("living",pair)
                val actors=plan.layers.filter{it.actor!=null}.associateBy{it.actor!!.role}
                assertEquals(setOf("model","human"),actors.keys)
                assertEquals(base,actors.getValue("model").actor!!.appearance)
                assertEquals(other,actors.getValue("human").actor!!.appearance)
                assertNotEquals(actors.getValue("model").instanceId,actors.getValue("human").instanceId)
                for(layer in actors.values){
                    val actor=requireNotNull(layer.actor)
                    assertEquals(raster(actor.appearance,actor.pose),raster(actor.appearance,actor.pose,layer=layer))
                }
                assertEquals(poses.getValue("idle"),raster(base,"idle"))
                assertEquals(otherDigest,raster(other,"idle"))
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_creature_matrix","id="+id+";renders="+(rendered-start)+";poses="+actions.size+";palettes="+body.palettes.size+";variants="+body.variants.size)})
                }catch(e:AssertionError){
                    val failure=id+": "+e.message.orEmpty()
                    failures.add(failure)
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_creature_matrix","failure="+failure)})
                }catch(e:Exception){
                    val failure=id+": "+e.javaClass.simpleName+": "+e.message.orEmpty()
                    failures.add(failure)
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_creature_matrix","failure="+failure)})
                }
            }
            assertTrue("all animal matrix comparisons "+failures,failures.isEmpty())
            assertEquals(15*(5*2+3),held)
            // The current Native rights boundary is a real failure, never a
            // substitute emblem or removal of the saved appearance.
            val brand=art.namedAppearance("wolf","r74-brand","Synthetic brand").copy(badge="gpt")
            assertTrue(runCatching{art.paintAppearance(brand,"idle")}.exceptionOrNull() is RestHomeBadgeUnavailable)
            assertNull(runBlocking{store.read()})
            assertNull(com.elementeracoast.app.core.local.LocalRestJournal(NativeWorkspace.persistence(context)).archive())
            inst.sendStatus(2,android.os.Bundle().apply{putString("coast_creature_matrix","total="+rendered+";held="+held)})
            checkpoint("R76_NATIVE_CREATURE_RASTER_MATRIX_OK")
        }
    }

    @Test fun actualStaticCascadePreservesPixels(){
        // Independent explicit drawing, not a second invocation of the
        // same CSS cascade. Check specificity, equal-weight source order,
        // descendants, inline override, variable fallback and local filter.
        val prefix="""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 80 80"><defs><filter id="blur"><feGaussianBlur stdDeviation="1"/></filter></defs>"""
        val styled=prefix+"""<style>.mark{fill:#ff0000}.mark{fill:#00ff00}#scene .mark{fill:var(--tone);stroke:var(--outline,#202020);stroke-width:2}rect.mark{opacity:.8}</style><g id="scene" style="--tone:#405080"><rect class="mark" x="10" y="10" width="40" height="40" style="fill:#e0a020;filter:url(#blur)"/><rect class="mark" x="50" y="50" width="20" height="20"/></g><rect class="mark" x="10" y="60" width="15" height="10"/></svg>"""
        val explicit=prefix+"""<g id="scene"><rect class="mark" x="10" y="10" width="40" height="40" fill="#e0a020" stroke="#202020" stroke-width="2" opacity=".8" filter="url(#blur)"/><rect class="mark" x="50" y="50" width="20" height="20" fill="#405080" stroke="#202020" stroke-width="2" opacity=".8"/></g><rect class="mark" x="10" y="60" width="15" height="10" fill="#00ff00" opacity=".8"/></svg>"""
        val a=NativeRaster.draw(styled,"whole",160,160)
        val b=NativeRaster.draw(explicit,"whole",160,160)
        try{assertTrue("exact RGBA cascade pixels",a.sameAs(b))}
        finally{a.recycle();b.recycle()}
        assertTrue(runCatching{NativeRaster.prepare(styled.replace("url(#blur)","url(https://example.invalid/a)"),"whole",160,160)}.isFailure)
        assertTrue(runCatching{NativeRaster.prepare(styled.replace("opacity:.8","unsupported-property:1"),"whole",160,160)}.isFailure)
        InstrumentationRegistry.getInstrumentation().sendStatus(2,android.os.Bundle().apply{putString("coast_checkpoint","R64_NATIVE_CASCADE_PIXELS_OK")})
    }

    @Test fun actualLandscapeDesktopPetKeyboardAndReturn(){
        with(Fixture()){
            assertFresh()
            val saved=seedHousehold()
            val prefs=context.getSharedPreferences("coast_desktop_pet_v1",android.content.Context.MODE_PRIVATE)
            assertFalse(prefs.getBoolean("enabled",false));assertFalse(prefs.getBoolean("shareInputDuration",false))
            openHome()
            state("休憩箱状态","household=saved")
            await("札记与设置").click()
            await("设置").click()
            tagged("desktop_pet_enable").click()
            awaitCondition("landscape_desktop_enabled"){prefs.getBoolean("enabled",false)}
            await("返回").click();await("返回").click();await("返回海岸日报",true).click();await("返回",true).click()
            val label="桌宠活动区"
            state(label,"mode=pet;actors=2")
            fun oriented(expected:Int):Boolean{
                var orientation=0
                val activity=resumedCoastActivity(inst)?:return false
                inst.runOnMainSync{orientation=activity.resources.configuration.orientation}
                return orientation==expected
            }
            try{
                device.setOrientationLeft()
                awaitCondition("actual_landscape_activity",60){device.displayWidth>device.displayHeight&&oriented(android.content.res.Configuration.ORIENTATION_LANDSCAPE)}
                state(label,"mode=pet;actors=2")
                awaitCondition("landscape_one_loop"){DesktopPetLifecycleObservation.activeLoops()==1}
                checkpoint("R60_NATIVE_LANDSCAPE_READY_OK")
                fun defaultAnchor(lane:android.graphics.Rect,handle:android.graphics.Rect):Boolean=
                    lane.contains(handle)&&handle.width()>0&&handle.height()>0&&
                        kotlin.math.abs(lane.right-handle.right)<=1&&
                        kotlin.math.abs((lane.top+lane.bottom)-(handle.top+handle.bottom))<=1
                val start=await("桌宠拖动区",true).visibleBounds
                val lane=await(label,true).visibleBounds
                assertTrue("initial default anchor in its actual lane",defaultAnchor(lane,start))
                val from=android.graphics.Point(start.centerX(),start.centerY())
                val to=android.graphics.Point((from.x-lane.width()/4).coerceAtLeast(lane.left+start.width()/2),from.y)
                assertTrue("real landscape drag",device.swipe(arrayOf(from,from,to),120))
                awaitCondition("landscape_real_drag"){val current=stateOf(label,inst.uiAutomation.rootInActiveWindow).orEmpty();current.contains(";held=true")&&!current.contains(";position=1.0;")}
                val moved=await("桌宠拖动区",true).visibleBounds
                assertTrue(lane.contains(moved));assertTrue(moved.centerX()<start.centerX())
                checkpoint("R60_NATIVE_LANDSCAPE_DRAG_OK")
                val composer=device.findObjects(By.clazz("android.widget.EditText").enabled(true)).singleOrNull()
                assertNotNull("actual landscape ordinary composer before IME",composer)
                requireNotNull(composer).click()
                val keyboard=inst.uiAutomation
                val info=keyboard.serviceInfo
                info.flags=info.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                keyboard.serviceInfo=info
                fun imeBounds():android.graphics.Rect?=keyboard.windows.singleOrNull{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD}?.let{android.graphics.Rect().also(it::getBoundsInScreen)}
                // Use the ordinary app window, not the active IME's tree or a
                // global EditText count that can include an extract editor.
                fun appRoot()=keyboard.windows.filter{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION}
                    .mapNotNull{it.root}.singleOrNull{it.packageName?.toString()==context.packageName}
                fun nodes(root:android.view.accessibility.AccessibilityNodeInfo?,predicate:(android.view.accessibility.AccessibilityNodeInfo)->Boolean):List<android.view.accessibility.AccessibilityNodeInfo>{
                    val result=mutableListOf<android.view.accessibility.AccessibilityNodeInfo>()
                    fun visit(node:android.view.accessibility.AccessibilityNodeInfo?){
                        if(node==null)return
                        if(predicate(node))result.add(node)
                        for(i in 0 until node.childCount)visit(node.getChild(i))
                    }
                    visit(root);return result
                }
                fun bounds(node:android.view.accessibility.AccessibilityNodeInfo)=android.graphics.Rect().also(node::getBoundsInScreen)
                fun focusedComposer(root:android.view.accessibility.AccessibilityNodeInfo?)=
                    nodes(root){it.className?.toString()=="android.widget.EditText"&&it.isEditable&&it.isEnabled&&it.isFocused&&it.isVisibleToUser}.singleOrNull()
                fun visibleNode(root:android.view.accessibility.AccessibilityNodeInfo?,description:String)=
                    nodes(root){it.contentDescription?.toString()==description&&it.isVisibleToUser}.singleOrNull()
                fun actualInsetBounds():android.graphics.Rect?{
                    val activity=resumedCoastActivity(inst)?:return null
                    var rect:android.graphics.Rect?=null
                    inst.runOnMainSync{
                        val decor=activity.window.decorView
                        val insets=decor.rootWindowInsets
                        if(insets!=null&&insets.isVisible(android.view.WindowInsets.Type.ime())){
                            val bottom=insets.getInsets(android.view.WindowInsets.Type.ime()).bottom
                            val window=activity.windowManager.currentWindowMetrics.bounds
                            if(bottom>0)rect=android.graphics.Rect(window.left,window.bottom-bottom,window.right,window.bottom)
                        }
                    }
                    return rect
                }
                fun reportIme(reason:String){
                    val root=appRoot()
                    val edits=nodes(root){it.className?.toString()=="android.widget.EditText"}
                    val details=edits.take(8).joinToString("|"){bounds(it).flattenToString()+",focused="+it.isFocused+",visible="+it.isVisibleToUser+",enabled="+it.isEnabled}
                    inst.sendStatus(2,android.os.Bundle().apply{putString("coast_ime_geometry",
                        "reason="+reason+";ime="+imeBounds()?.flattenToString()+";inset="+actualInsetBounds()?.flattenToString()+
                        ";appEditors="+edits.size+";editBounds="+details+";pet="+visibleNode(root,"桌宠拖动区")?.let{bounds(it).flattenToString()}+
                        ";lane="+visibleNode(root,label)?.let{bounds(it).flattenToString()})})
                }
                awaitCondition("landscape_actual_ime"){imeBounds()?.let{it.width()>0&&it.height()>0}==true&&actualInsetBounds()!=null}
                reportIme("ime_open")
                fun verifyAvoidance(){
                    // Wait for actual insets and layout/focus, not a fixed sleep.
                    try{awaitCondition("landscape_app_editor_and_pet"){
                        val root=appRoot()
                        focusedComposer(root)?.let{bounds(it).width()>0&&bounds(it).height()>0}==true&&
                            visibleNode(root,"桌宠拖动区")!=null&&visibleNode(root,label)!=null&&
                            imeBounds()!=null&&actualInsetBounds()!=null
                    }}catch(e:Exception){reportIme("layout_missing");throw e}
                    val root=requireNotNull(appRoot()){"ordinary app accessibility window missing"}
                    val key=requireNotNull(imeBounds()){"actual IME window missing"}
                    val inset=requireNotNull(actualInsetBounds()){"actual IME insets missing"}
                    assertTrue("actual IME occupies nonempty bounds",key.width()>0&&key.height()>0&&inset.width()>0&&inset.height()>0)
                    val input=bounds(requireNotNull(focusedComposer(root)){"focused ordinary app composer missing"})
                    val handle=bounds(requireNotNull(visibleNode(root,"桌宠拖动区")){"actual app pet handle missing"})
                    val reserved=bounds(requireNotNull(visibleNode(root,label)){"actual app pet lane missing"})
                    reportIme("avoidance")
                    assertTrue(reserved.contains(handle))
                    assertTrue("actual pet remains visible",handle.width()>0&&handle.height()>0)
                    assertTrue("actual composer remains visible",input.width()>0&&input.height()>0)
                    assertFalse("composer overlaps actual IME",android.graphics.Rect.intersects(input,key))
                    assertFalse("composer overlaps IME inset",android.graphics.Rect.intersects(input,inset))
                    assertFalse("pet overlaps composer",android.graphics.Rect.intersects(handle,input))
                    assertFalse("pet overlaps IME",android.graphics.Rect.intersects(handle,key))
                    assertFalse("pet overlaps IME inset",android.graphics.Rect.intersects(handle,inset))
                }
                verifyAvoidance()
                checkpoint("R60_NATIVE_LANDSCAPE_IME_AVOIDANCE_OK")
                val animationScale=android.provider.Settings.Global.getFloat(context.contentResolver,android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1f)
                assertTrue("system animator scale must permit actual animation",animationScale>0f)
                val samples=RestHomeWindowFrameSample(inst)
                try{
                    // Genuine synthetic input events, not injected animation state.
                    // Keep activity present for a fixed measurement interval; no text is read or logged.
                    repeat(10){
                        assertTrue(device.pressKeyCode(android.view.KeyEvent.KEYCODE_A))
                        awaitCondition("landscape_input_activity",10){stateOf(label,appRoot())?.contains(";typing=true;")==true&&DesktopPetLifecycleObservation.activeMotions()>0}
                        SystemClock.sleep(550)
                    }
                }finally{samples.close()}
                inst.sendStatus(2,android.os.Bundle().apply{putString("coast_window_metrics","scenario=landscape_real_input_animation;animatorScale="+animationScale+";"+samples.summary())})
                verifyAvoidance()
                checkpoint("R60_NATIVE_LANDSCAPE_ACTIVITY_OK")
                fun returnedToCurrentLane():Boolean{
                    val root=appRoot()
                    val laneNode=visibleNode(root,label)?:return false
                    val handleNode=visibleNode(root,"桌宠拖动区")?:return false
                    if(!laneNode.refresh()||!handleNode.refresh())return false
                    return laneNode.stateDescription?.toString()?.contains(";position=1.0;vertical=0.5;held=false")==true&&
                        defaultAnchor(bounds(laneNode),bounds(handleNode))
                }
                try{awaitCondition("landscape_drag_return",prefs.getInt("stay",8).toLong()+5){returnedToCurrentLane()}}
                catch(e:Exception){reportIme("drag_return_failed");throw e}
                reportIme("drag_return")
                verifyAvoidance()
                checkpoint("R60_NATIVE_LANDSCAPE_DRAG_RETURN_OK")
                assertTrue(device.pressBack())
                awaitCondition("landscape_keyboard_closed"){imeBounds()==null&&actualInsetBounds()==null}
                device.setOrientationNatural()
                awaitCondition("actual_portrait_activity",60){device.displayHeight>device.displayWidth&&oriented(android.content.res.Configuration.ORIENTATION_PORTRAIT)}
                state(label,"mode=pet;actors=2")
                awaitCondition("portrait_one_quiet_loop"){DesktopPetLifecycleObservation.activeLoops()==1&&DesktopPetLifecycleObservation.activeMotions()==0&&stateOf(label,inst.uiAutomation.rootInActiveWindow)?.contains(";position=1.0;vertical=0.5;held=false")==true}
                val portraitHandle=await("桌宠拖动区",true).visibleBounds
                assertTrue("portrait default anchor in current lane",defaultAnchor(await(label,true).visibleBounds,portraitHandle))
                assertEquals(saved,runBlocking{store.read()})
                assertFalse(prefs.getBoolean("shareInputDuration",false))
                assertNull(com.elementeracoast.app.core.local.LocalRestJournal(NativeWorkspace.persistence(context)).archive())
                checkpoint("R60_NATIVE_LANDSCAPE_PORTRAIT_RETURN_OK")
            }finally{
                device.setOrientationNatural()
                device.unfreezeRotation()
            }
        }
    }
}
