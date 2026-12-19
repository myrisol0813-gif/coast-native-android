package com.elementeracoast.app.feature.shell

import android.content.Intent
import androidx.compose.ui.platform.ComposeView
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.elementeracoast.app.feature.records.CoverCrop
import com.elementeracoast.app.feature.records.CoverEditor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.elementeracoast.app.core.local.NativeWorkspace
import com.elementeracoast.app.feature.wolf.WolfStore
import com.elementeracoast.app.ui.theme.CoastThemePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OrbitEntryDeviceTest {
    @Test fun drawerDeckAndRoomNavigation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        // Use an empty offline emulator workspace, without a server account.
        check(NativeWorkspace.select(context, true))
        NativeWorkspace.initialize(context)
        WolfStore(NativeWorkspace.persistence(context)).setTheme(CoastThemePreset.Orbit)
        val launch = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        fun control(label: String): UiObject2 {
            val selector = By.descContains(label)
            for (i in 0 until 30) {
                (device.findObject(selector) ?: device.findObject(By.textContains(label)))?.let { return it }
                Thread.sleep(200)
            }
            error("Missing control: " + label)
        }
        fun mark(step:String){instrumentation.sendStatus(2,android.os.Bundle().apply{putString("orbit_checkpoint",step)})}
        mark("MODEL_LCD")
        control("打开侧边栏")
        // The actual LCD already exposes a labelled click action; do not guess its x-coordinate.
        fun modelNode(node:android.view.accessibility.AccessibilityNodeInfo?):android.view.accessibility.AccessibilityNodeInfo? {
            if(node==null)return null
            if(node.isVisibleToUser&&node.isEnabled&&node.actionList.any{it.id==android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK&&it.label?.toString()=="选择模型"})return node
            for(i in 0 until node.childCount)modelNode(node.getChild(i))?.let{return it}
            return null
        }
        var accepted=false
        for(i in 0 until 30){
            if(android.os.Build.VERSION.SDK_INT>=34)instrumentation.uiAutomation.clearCache()
            val node=modelNode(instrumentation.uiAutomation.rootInActiveWindow)
            if(node?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)==true){accepted=true;break}
            Thread.sleep(200)
        }
        assertTrue("Model LCD labelled click must be accepted",accepted)
        control("当前模型 · 推理强度")
        mark("DRAWER_OPEN")
        device.pressBack()
        control("打开侧边栏").click()
        val card = control("同轨光碟机")
        assertEquals(1, device.findObjects(By.text("ORBIT  /  EC–0711")).size)
        assertTrue(control("搜索窗口与原文").visibleBounds.centerY() < card.visibleBounds.centerY())
        assertTrue(card.visibleBounds.centerY() < control("纪念日").visibleBounds.centerY())
        mark("DRAWER_ORDER_VERIFIED")
        mark("DECK_OPEN")
        control("同轨光碟机").click()
        control("前往唱片机")
        control("知道了").click()
        control("关闭光碟机")
        device.waitForIdle()
        mark("STICKER_SELECT")
        // Resolve hit targets from the actual WebView: WebView versions expose the
        // same button as text or description, and the decorative sticker can overlap.
        fun deckValue(expression:String):String {
            val latch=java.util.concurrent.CountDownLatch(1)
            val result=java.util.concurrent.atomic.AtomicReference("")
            instrumentation.runOnMainSync {
                fun find(view:android.view.View):android.webkit.WebView? {
                    if(view is android.webkit.WebView&&view.isShown&&view.isAttachedToWindow&&view.width>0)return view
                    if(view is android.view.ViewGroup)for(i in 0 until view.childCount)find(view.getChildAt(i))?.let{return it}
                    return null
                }
                val view=android.view.inspector.WindowInspector.getGlobalWindowViews().asReversed().firstNotNullOfOrNull{find(it)}
                if(view==null)latch.countDown()
                else {
                    val origin=IntArray(2)
                    view.getLocationOnScreen(origin)
                    view.evaluateJavascript("(function(){const originX=${origin[0]},originY=${origin[1]},viewWidth=${view.width};${expression}})()") {
                        result.set(it.orEmpty());latch.countDown()
                    }
                }
            }
            if(!latch.await(3,java.util.concurrent.TimeUnit.SECONDS))return ""
            return result.get()
        }
        fun tapDeckControl(selector:String) {
            val target=org.json.JSONObject.quote(selector)
            val script="""
                const node=document.querySelector($target);if(!node)return null;
                const r=node.getBoundingClientRect(),x=r.left+r.width/2,y=r.top+r.height/2;
                if(!node.contains(document.elementFromPoint(x,y)))return null;
                const scale=viewWidth/innerWidth;
                return [originX+x*scale,originY+y*scale];
            """
            val deadline=android.os.SystemClock.uptimeMillis()+20_000
            while(android.os.SystemClock.uptimeMillis()<deadline) {
                val value=deckValue(script)
                if(value.startsWith("[")){
                    val point=org.json.JSONArray(value)
                    assertTrue("Sticker WebView tap rejected",device.click(point.getDouble(0).toInt(),point.getDouble(1).toInt()))
                    return
                }
                Thread.sleep(200)
            }
            error("Sticker control has no visible hit target")
        }
        fun expectStickerState(expression:String,reason:String) {
            val deadline=android.os.SystemClock.uptimeMillis()+20_000
            while(android.os.SystemClock.uptimeMillis()<deadline) {
                if(deckValue(expression)=="true")return
                Thread.sleep(200)
            }
            error(reason)
        }
        for (label in listOf("点点","海岸灯塔","同轨纪念")) {
            tapDeckControl(".ec-key[data-do=sticker]")
            expectStickerState("const t=document.querySelector('.ec-trayhead strong');return Boolean(t&&t.textContent==='机身贴纸'&&t.getClientRects().length);","Sticker picker did not open")
            tapDeckControl(".ec-options button[aria-label='$label']")
            expectStickerState("return document.querySelector('.ec-key[data-do=sticker]').getAttribute('aria-expanded')==='false';","Sticker picker did not close")
            tapDeckControl(".ec-key[data-do=sticker]")
            expectStickerState("return document.querySelector(\".ec-options button[aria-label='$label']\")?.getAttribute('aria-pressed')==='true';","Sticker selection did not persist")
            tapDeckControl(".ec-trayhead button[data-do=dismiss]")
            expectStickerState("return document.querySelector('.ec-tray').hidden;","Sticker picker did not dismiss")
        }
        mark("MUSIC_MODE")
        // Match the exact navigation key, not an ancestor or another label
        // containing the word 音乐. Use the real WebView accessibility action.
        fun exactMusicNode(node:android.view.accessibility.AccessibilityNodeInfo?):android.view.accessibility.AccessibilityNodeInfo?{
            if(node==null)return null
            if(node.isVisibleToUser&&node.isEnabled&&node.isClickable&&(node.contentDescription?.toString()=="音乐"||node.text?.toString()=="音乐"))return node
            for(i in 0 until node.childCount)exactMusicNode(node.getChild(i))?.let{return it}
            return null
        }
        var musicAccepted=false
        for(i in 0 until 30){
            if(android.os.Build.VERSION.SDK_INT>=34)instrumentation.uiAutomation.clearCache()
            val node=exactMusicNode(instrumentation.uiAutomation.rootInActiveWindow)
            if(node!=null){
                val bounds=android.graphics.Rect();node.getBoundsInScreen(bounds)
                if(!bounds.isEmpty&&device.click(bounds.centerX(),bounds.centerY())){musicAccepted=true;break}
            }
            Thread.sleep(200)
        }
        assertTrue("Music key accessibility click must be accepted",musicAccepted)
        mark("MUSIC_KEY_ACCEPTED")
        // Inspect only fixed DOM state/geometry in this synthetic offline test.
        // No message content, screenshots or WebView logs are printed.
        // The player publishes position updates while this panel is visible.
        mark("MUSIC_DOM_QUERY")
        if(android.os.Build.VERSION.SDK_INT>=29){
            var result=""
            for(attempt in 0 until 20){
                val latch=java.util.concurrent.CountDownLatch(1)
                val outcome=java.util.concurrent.atomic.AtomicReference("")
                instrumentation.runOnMainSync{
                    try{
                        fun find(v:android.view.View):android.webkit.WebView?{
                            if(v is android.webkit.WebView&&v.isShown)return v
                            if(v is android.view.ViewGroup)for(i in 0 until v.childCount)find(v.getChildAt(i))?.let{return it}
                            return null
                        }
                        val view=android.view.inspector.WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull{find(it)}
                        if(view==null){outcome.set("NO_VIEW");latch.countDown()}
                        else view.evaluateJavascript("(function(){const u=document.querySelector('.ec-unit'),m=document.querySelector('.ec-music'),b=document.querySelector('[data-do=musicBack]');if(!u||!m||!b)return 'MISSING';const r=b.getBoundingClientRect();return (u.dataset.mode==='music'&&!m.hidden?'MUSIC':'NAV')+'_'+(r.width>0&&r.height>0&&r.bottom<=innerHeight&&r.top>=0?'VISIBLE':'CLIPPED');})()"){value->outcome.set(value.orEmpty().trim('"'));latch.countDown()}
                    }catch(e:Throwable){outcome.set("QUERY_EXCEPTION");latch.countDown()}
                }
                if(!latch.await(2,java.util.concurrent.TimeUnit.SECONDS)){result="CALLBACK_TIMEOUT";break}
                result=outcome.get()
                if(result=="MUSIC_VISIBLE"||result=="QUERY_EXCEPTION")break
                Thread.sleep(200)
            }
            when(result){
                "MUSIC_VISIBLE"->mark("MUSIC_DOM_VISIBLE")
                "MUSIC_CLIPPED"->mark("MUSIC_DOM_CLIPPED")
                "NAV_VISIBLE","NAV_CLIPPED"->mark("MUSIC_DOM_NAV")
                "NO_VIEW"->mark("MUSIC_DOM_NO_VIEW")
                "QUERY_EXCEPTION"->mark("MUSIC_DOM_EXCEPTION")
                "CALLBACK_TIMEOUT"->mark("MUSIC_DOM_TIMEOUT")
                else->mark("MUSIC_DOM_MISSING")
            }
            assertEquals("Music console must be visible in the actual WebView","MUSIC_VISIBLE",result)
        }
        mark("MUSIC_RETURN_VISIBLE")
        val back=control("返回导航")
        assertTrue("Music return control has a visible hit area",!back.visibleBounds.isEmpty)
        mark("MUSIC_PROGRESS_VISIBLE")
        val seek=control("播放进度")
        assertTrue("Music progress has a visible hit area",!seek.visibleBounds.isEmpty)
        mark("MUSIC_CLOSE_VISIBLE")
        control("Daisy Bell")
        mark("MUSIC_DEFAULT_TRACK")
        control("关闭光碟机")
        mark("MUSIC_FULL_PLAYER")
        control("打开全屏播放").click()
        control("曲评")
        control("当前播放").click()
        control("收起").click()
        device.waitForIdle()
        device.pressBack()
        control("返回导航")
        mark("MUSIC_RETURN_CLICK")
        control("返回导航").click()
        control("音乐")
        assertTrue("Music console must leave on return",device.wait(Until.gone(By.desc("返回导航")),6000))
        mark("LIGHTHOUSE_SELECT")
        control("灯塔来信").click()
        mark("DECK_GEOMETRY")
        val disc = control("播放或暂停").visibleBounds
        val channel = control("进入灯塔来信").visibleBounds
        assertTrue("Portrait disc is too small: $disc", disc.width() > device.displayWidth / 2)
        assertTrue("Keypad must be below the disc: $disc / $channel", channel.top >= disc.bottom)
        control("进入灯塔来信")
        mark("LIGHTHOUSE_ENTER")
        control("进入灯塔来信").click()
        assertTrue(device.wait(Until.gone(By.desc("进入灯塔来信")), 6000))
        control("打开侧边栏")
        // The single-line LCD exposes the active room as its accessibility state.
        fun hasLighthouseState(node: android.view.accessibility.AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            if (node.stateDescription?.contains("灯塔来信") == true) return true
            return (0 until node.childCount).any { hasLighthouseState(node.getChild(it)) }
        }
        mark("LIGHTHOUSE_STATE")
        assertTrue("Active room should be Lighthouse", (0 until 30).any {
            hasLighthouseState(instrumentation.uiAutomation.rootInActiveWindow).also { found ->
                if (!found) Thread.sleep(200)
            }
        })
        mark("DECK_REOPEN_BACK")
        control("打开侧边栏").click()
        control("同轨光碟机").click()
        control("进入灯塔来信")
        control("关闭光碟机")
        control("换一张贴纸").click()
        control("同轨纪念")
        control("点点").click()
        device.pressBack()
        control("同轨光碟机")
        device.pressBack()
        control("打开侧边栏")
        // Exercise the production crop surface with real touch events and an
        // existing packaged image. The storage round trip runs in RecordsPlaybackDeviceTest.
        mark("COVER_TOUCH")
        val image=android.graphics.BitmapFactory.decodeResource(context.resources,com.elementeracoast.app.R.drawable.orbit_disc)
        val choice=java.util.concurrent.atomic.AtomicReference<CoverCrop?>()
        lateinit var editor:ComposeView
        instrumentation.runOnMainSync{
            val activity=ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first()
            editor=ComposeView(activity).apply{
                setContent{CoverEditor(image,{choice.set(it)},{choice.set(null)})}
            }
            activity.addContentView(editor,android.view.ViewGroup.LayoutParams(-1,-1))
        }
        try{
            device.waitForIdle()
            val zoom=control("缩放封面").visibleBounds
            device.click(zoom.centerX(),zoom.centerY())
            device.waitForIdle()
            val frame=control("封面取景框").visibleBounds
            assertTrue(kotlin.math.abs(frame.width()-frame.height())<=2)
            device.swipe(frame.centerX(),frame.centerY(),frame.centerX()+frame.width()/4,frame.centerY()-frame.height()/6,20)
            device.waitForIdle()
            assertTrue(choice.get()==null)
            control("确认封面").click()
            device.waitForIdle()
            val crop=requireNotNull(choice.get())
            assertTrue(crop.zoom>1f&&crop.x<.5f&&crop.y>.5f)
        }finally{
            instrumentation.runOnMainSync{(editor.parent as android.view.ViewGroup).removeView(editor)}
        }
        mark("COMPLETE")
    }
}
