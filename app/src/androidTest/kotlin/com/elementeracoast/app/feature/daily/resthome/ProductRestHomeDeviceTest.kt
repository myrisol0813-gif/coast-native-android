package com.elementeracoast.app.feature.daily.resthome

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.elementeracoast.app.core.local.NativeWorkspace
import com.elementeracoast.app.core.model.RestHomeContract
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.max

@RunWith(AndroidJUnit4::class)
class ProductRestHomeDeviceTest{
    private data class Delta(val mae:Double,val high:Double,val alpha:Double,val count:Int){
        fun pass()=mae<=8.0&&high<=.10&&alpha<=8.0
    }
    private fun compare(a:Bitmap,b:Bitmap):Delta{
        assertEquals(b.width,a.width);assertEquals(b.height,a.height)
        val count=a.width*a.height;val x=IntArray(count);val y=IntArray(count)
        a.getPixels(x,0,a.width,0,0,a.width,a.height);b.getPixels(y,0,b.width,0,0,b.width,b.height)
        var sum=0L;var alpha=0L;var severe=0;var foreground=0
        for(i in x.indices){
            val p=x[i];val q=y[i];val pa=Color.alpha(p);val qa=Color.alpha(q)
            if(max(pa,qa)<8)continue
            foreground++;alpha+=abs(pa-qa)
            fun white(v:Int,a:Int)=(v*a+255*(255-a)+127)/255
            val r=abs(white(Color.red(p),pa)-white(Color.red(q),qa))
            val g=abs(white(Color.green(p),pa)-white(Color.green(q),qa))
            val blue=abs(white(Color.blue(p),pa)-white(Color.blue(q),qa))
            sum+=r+g+blue;if(maxOf(r,g,blue)>36||abs(pa-qa)>36)severe++
        }
        assertTrue("nonempty foreground",foreground>0)
        return Delta(sum/(foreground*3.0),severe/foreground.toDouble(),alpha/foreground.toDouble(),foreground)
    }
    @Test fun savedDualRolesThreeActualRooms(){
        val inst=InstrumentationRegistry.getInstrumentation();val context=inst.targetContext
        require(context.packageName=="com.elementeracoast.app.resthomevalidation"){"isolated package required"}
        val navigation=RestHomeWardrobeDeviceTest.Fixture("com.elementeracoast.app.resthomevalidation")
        navigation.assertFresh()
        val assets=inst.context.assets
        fun bytes(path:String)=assets.open("rest-home-product/"+path).use{it.readBytes()}
        fun bitmap(path:String)=bytes(path).let{requireNotNull(BitmapFactory.decodeByteArray(it,0,it.size))}
        fun json(path:String)=Json.parseToJsonElement(bytes(path).decodeToString()).jsonObject
        fun receipt(msg:String){inst.sendStatus(2,Bundle().apply{putString("stream","\n"+msg+"\n")})}
        val art=navigation.art;val household=RestHomeContract.decode(art.catalog,bytes("household.json").decodeToString())
        val store=navigation.store
        runBlocking{
            assertNull(store.read());assertEquals(household,store.saveLocal(0,household))
            assertEquals(household,RestHomeHouseholds.production(context,art.catalog).read())
        }
        // The current product only shows the model inside during a real
        // active cycle. Seed that cycle through the actual local tool transaction,
        // never by bypassing PetScreen's visibility condition.
        val persistence=NativeWorkspace.persistence(context)
        val cache=com.elementeracoast.app.core.remote.RemoteCacheStore(persistence,strictReads=true)
        val cid="r65-original-art-source";val model="local:fixture/model"
        cache.putConversations(listOf(com.elementeracoast.app.core.remote.RemoteConversation(cid,"Synthetic original art source")))
        val cfg=com.elementeracoast.app.core.model.ConversationContextSettings(localModelToolsEnabled=true,localModelWriteEnabled=true)
        val entry=com.elementeracoast.app.core.remote.RemoteTurn("r65-art-turn",user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant("r65-art-user","Synthetic entry"))))
        val history=com.elementeracoast.app.core.remote.RemoteHistory(conversationId=cid,contextSettings=cfg,turns=listOf(entry))
        cache.putHistory(cid,history)
        val journal=com.elementeracoast.app.core.local.LocalRestJournal(persistence,art.loaded)
        journal.saveSettings(0,com.elementeracoast.app.core.local.LocalRestJournal.Settings(rest_enabled=true))
        val session=requireNotNull(com.elementeracoast.app.core.local.LocalToolSession.open(persistence,cid,entry.id,com.elementeracoast.app.core.remote.RemoteCrossWindowRequest("off"),com.elementeracoast.app.core.remote.RemoteDeskSlip(contextBudget=com.elementeracoast.app.core.remote.RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=art.loaded))
        val enteredCycle=session.execute("r65-art-enter","rest_home_write_note","""{"kind":"enter","body":"Synthetic original art note","reason":"fixture","emotion":"calm","energy":"low"}""")
        assertTrue(enteredCycle.output,enteredCycle.ok)
        assertEquals(JsonNull,journal.settings()["model_anchor"])
        val journalBefore=requireNotNull(journal.archive())
        receipt("PRODUCT_REST_HOME_SAVED_LOCAL revision=1 distinctRoles=2 isolated=true activeCycle=true")
        val device=navigation.device
        val launch=requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        fun trace(reason:String){
            receipt("PRODUCT_REST_HOME_OBSERVE reason="+reason+" home="+device.hasObject(By.res("daily_home_list"))+" entry="+device.hasObject(By.res("daily_rest_home_entry").clickable(true))+" petBack="+device.hasObject(By.desc("返回海岸日报"))+" status="+device.hasObject(By.desc("休憩箱状态"))+" living="+device.hasObject(By.desc("休憩箱画面 living")))
            for(e in RestHomeObservation.snapshot())receipt("PRODUCT_REST_HOME_TRACE "+e.line())
        }
        fun control(label:String,seconds:Long=20):UiObject2{
            val deadline=SystemClock.elapsedRealtime()+seconds*1000
            while(SystemClock.elapsedRealtime()<deadline){
                (device.findObject(By.desc(label))?:device.findObject(By.text(label)))?.let{return it}
                SystemClock.sleep(200)
            }
            trace("missing_control")
            error("missing control: "+label)
        }
        fun homeList()=navigation.await("海岸日报入口列表",true)
        val entered=navigation.openHome()
        fun stateOf(label:String,node:android.view.accessibility.AccessibilityNodeInfo?)=navigation.stateOf(label,node)
        val failures=mutableListOf<String>()
        fun scene(room:String,phase:String,start:Long,expectCache:Boolean=false,expectFresh:Boolean=false){
            val label="休憩箱画面 "+room
            val phaseState=navigation.sceneResult(room)
            assertTrue(phaseState,phaseState.contains(";phase=ready;household=saved;humanEnabled=true;modelPresent=true;furniture=ready"))
            navigation.awaitCondition("original_art_canvas_"+room,90){
                device.hasObject(By.desc(label))&&RestHomeObservation.snapshot().any{it.room==room&&it.stage=="CANVAS_DRAWN"}
            }
            val objectView=control(label,90)
            val state=requireNotNull(stateOf(label,inst.uiAutomation.rootInActiveWindow))
            val manifest=json(room+"/manifest.json")
            val expectedLayers=manifest.getValue("layers").jsonArray.size
            assertTrue(state.contains("layers="+expectedLayers+";actors=2;"))
            if(expectCache)assertTrue("room revisit should have no misses",state.contains(";misses=0;"))
            if(expectFresh)assertTrue("reopened page must render new cache",state.contains(";hits=0;misses="+expectedLayers+";"))
            device.waitForIdle()
            val b=objectView.visibleBounds
            val screen=requireNotNull(inst.uiAutomation.takeScreenshot())
            val crop=Bitmap.createBitmap(screen,b.left,b.top,b.width(),b.height())
            val expected=bitmap(room+"/room.png")
            assertEquals("original density canvas width",expected.width,crop.width)
            assertEquals("original density canvas height",expected.height,crop.height)
            val d=compare(crop,expected)
            receipt("PRODUCT_REST_HOME_ROUTE room="+room+" phase="+phase+" routeMs="+(SystemClock.elapsedRealtime()-start)+" "+state+" "+RestHomeObservation.metrics(room)+" mae="+d.mae+" high="+d.high+" alphaMae="+d.alpha+" viewport="+b.width()+"x"+b.height())
            if(!d.pass())failures.add(room+"/route/"+phase)
            crop.recycle();screen.recycle();expected.recycle()
        }
        try{
            // Require the actual page after the real click, separately from the canvas.
            control("返回海岸日报")
            control("休憩箱状态")
            receipt("PRODUCT_REST_HOME_ENTRY actualPage=true")
            scene("living","first_page",entered)
        }catch(e:Exception){
            trace("first_route_failure")
            // Only after a failed initial observation; never prewarm a successful first page.
            // The direct test uses the same locked environment and new JNI timing contract.
            val events=RestHomeObservation.snapshot()
            val lastStart=events.indexOfLast{it.stage=="RENDER_START"}
            val terminal=events.indexOfLast{it.stage in setOf("RENDER_ERROR","RENDER_CANCELLED","FRAME_READY")}
            if(lastStart<0||terminal>lastStart){
                try{
                    val layer=art.plan("living",household).layers.first()
                    val probe=NativeRaster.drawDetailed(art.paint(layer),"whole",720,684)
                    val expected=bitmap("living/0.png");val d=compare(probe.bitmap,expected)
                    receipt("PRODUCT_REST_HOME_NATIVE_PROBE result="+(if(d.pass())"PASS"else"PIXEL_FAIL")+" backend="+probe.backend+" mae="+d.mae+" high="+d.high+" alphaMae="+d.alpha+" "+probe.timings.summary())
                    probe.bitmap.recycle();expected.recycle()
                }catch(f:Exception){receipt("PRODUCT_REST_HOME_NATIVE_PROBE result=ERROR category="+RestHomeObservation.category(f))}
                catch(f:LinkageError){receipt("PRODUCT_REST_HOME_NATIVE_PROBE result=ERROR category="+RestHomeObservation.category(f))}
            }else receipt("PRODUCT_REST_HOME_NATIVE_PROBE result=SKIPPED_ACTIVE_RENDER")
            throw e
        }
        // Real background/resume on the same room. The foreground cache is
        // rebuilt on resume and the authoritative cycle/household stay intact.
        val backgroundBefore=RestHomeObservation.snapshot().count{it.stage=="BACKGROUND"}
        val cacheClosedBefore=RestHomeRenderCache.closedPages.get()
        assertTrue(device.pressHome())
        navigation.awaitCondition("original_art_background",30){RestHomeObservation.snapshot().count{it.stage=="BACKGROUND"}>backgroundBefore}
        assertFalse(device.hasObject(By.desc("休憩箱画面 living")))
        var start=SystemClock.elapsedRealtime()
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        navigation.awaitCondition("original_art_resume_cache_replaced",90){RestHomeRenderCache.closedPages.get()>cacheClosedBefore}
        scene("living","foreground_resume",start,expectFresh=true)
        assertEquals(household,runBlocking{store.read()})
        assertEquals(journalBefore,journal.archive())
        receipt("R65_NATIVE_ROOM_BACKGROUND_RESUME_OK")
        start=SystemClock.elapsedRealtime();control("书房").click();scene("study","first_room",start)
        start=SystemClock.elapsedRealtime();control("卧室").click();scene("bedroom","first_room",start)
        start=SystemClock.elapsedRealtime();control("客厅").click();scene("living","cache_revisit",start,true)
        // Switch quickly, leave and reopen using actual product navigation.
        control("书房").click();control("卧室").click();scene("bedroom","rapid_switch",SystemClock.elapsedRealtime())
        val closedBefore=RestHomeRenderCache.closedPages.get()
        control("刷新").click()
        // Wait until the real old frame is removed, not just a generic back click.
        assertTrue(device.wait(Until.gone(By.descContains("休憩箱画面")),6000))
        control("返回海岸日报").click()
        homeList()
        assertTrue(device.wait(Until.gone(By.desc("返回海岸日报")),6000))
        assertTrue(device.wait(Until.gone(By.descContains("休憩箱画面")),6000))
        assertTrue("page cache actually closed",RestHomeRenderCache.closedPages.get()>closedBefore)
        start=navigation.enterHome(scroll=false,room="bedroom")
        receipt("PRODUCT_REST_HOME_RETURN homeVisible=true petCardVisible=true cacheClosed="+(RestHomeRenderCache.closedPages.get()-closedBefore))
        control("返回海岸日报");control("休憩箱状态");scene("bedroom","reopened",start,expectFresh=true)
        val closeAfter=RestHomeRenderCache.closedPages.get()
        control("返回海岸日报").click();homeList()
        assertTrue(device.wait(Until.gone(By.descContains("休憩箱画面")),6000))
        assertTrue("reopened cache disposed",RestHomeRenderCache.closedPages.get()>closeAfter)
        trace("route_lifecycle_complete")
        assertEquals(household,runBlocking{store.read()})
        assertEquals(journalBefore,journal.archive())
        assertEquals(history.turns,requireNotNull(cache.history(cid)).turns)
        receipt("PRODUCT_REST_HOME_ROUTE_LIFECYCLE_OK")
        // Separate exact per-layer gate: uses the product painter, not Web-painted input.
        for(room in listOf("living","study","bedroom")){
            val manifest=json(room+"/manifest.json");val list=manifest.getValue("layers").jsonArray
            val plan=art.plan(room,household);assertEquals(list.size,plan.layers.size)
            for((i,layer) in plan.layers.withIndex()){
                val e=list[i].jsonObject
                assertEquals(e.str("id"),layer.id);assertEquals(e.str("part"),layer.part);assertEquals(e.str("path"),layer.path)
                assertEquals(e.num("x"),layer.x,1e-6);assertEquals(e.num("y"),layer.y,1e-6);assertEquals(e.num("w"),layer.width,1e-6);assertEquals(e.num("h"),layer.height,1e-6)
                assertEquals(e.getValue("mirror").jsonPrimitive.boolean,layer.mirror)
                assertEquals(e["role"]?.jsonPrimitive?.contentOrNull,layer.actor?.role);assertEquals(e["anchor"]?.jsonPrimitive?.contentOrNull,layer.actor?.anchorId)
                val w=e.getValue("width").jsonPrimitive.int;val h=e.getValue("height").jsonPrimitive.int
                val source=art.paint(layer)
                val actual=NativeRaster.drawDetailed(source,layer.part,w,h);val expected=bitmap(room+"/"+i+".png")
                val d=compare(actual.bitmap,expected)
                receipt("PRODUCT_REST_HOME_LAYER room="+room+" id="+layer.id+" part="+layer.part+" backend="+actual.backend+" mae="+d.mae+" high="+d.high+" alphaMae="+d.alpha+" active="+d.count+" "+actual.timings.summary())
                if(!d.pass())failures.add(room+"/"+layer.id+"/"+layer.part)
                if(i==0){
                    val without=NativeRaster.draw(source,layer.part,w,h,false)
                    val effect=compare(actual.bitmap,without).mae;val browserWithout=bitmap(room+"/unfiltered.png");val ref=compare(expected,browserWithout).mae
                    receipt("PRODUCT_REST_HOME_FILTER room="+room+" nativeMae="+effect+" browserMae="+ref)
                    if(ref>=.05&&effect<ref*.35)failures.add(room+"/filter")
                    without.recycle();browserWithout.recycle()
                }
                actual.bitmap.recycle();expected.recycle()
            }
        }
        val mem=Debug.MemoryInfo().also{Debug.getMemoryInfo(it)}
        receipt("PRODUCT_REST_HOME_PERF api="+android.os.Build.VERSION.SDK_INT+" abi="+android.os.Build.SUPPORTED_ABIS.joinToString(",")+" pssKb="+mem.totalPss+" routeMsIncludesUi=true animation=NOT_MEASURED energy=NOT_MEASURED physicalDevice=false staticRedraw=NOT_MEASURED")
        assertTrue("product original comparison failures: "+failures.joinToString(),failures.isEmpty())
        receipt("PRODUCT_REST_HOME_THREE_ROOMS_OK")
    }
}
