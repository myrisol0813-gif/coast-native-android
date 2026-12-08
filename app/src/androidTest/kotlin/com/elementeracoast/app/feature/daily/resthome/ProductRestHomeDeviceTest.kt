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
        require(context.packageName.endsWith(".resthomevalidation")){"isolated package required"}
        val assets=inst.context.assets
        fun bytes(path:String)=assets.open("rest-home-product/"+path).use{it.readBytes()}
        fun bitmap(path:String)=bytes(path).let{requireNotNull(BitmapFactory.decodeByteArray(it,0,it.size))}
        fun json(path:String)=Json.parseToJsonElement(bytes(path).decodeToString()).jsonObject
        fun receipt(msg:String){inst.sendStatus(2,Bundle().apply{putString("stream","\n"+msg+"\n")})}
        check(NativeWorkspace.select(context,true));NativeWorkspace.initialize(context)
        val art=RestHomeArtwork(context);val household=RestHomeContract.decode(art.catalog,bytes("household.json").decodeToString())
        val store=RestHomeHouseholds.production(context,art.catalog)
        runBlocking{
            assertNull(store.read());assertEquals(household,store.saveLocal(0,household))
            assertEquals(household,RestHomeHouseholds.production(context,art.catalog).read())
        }
        receipt("PRODUCT_REST_HOME_SAVED_LOCAL revision=1 distinctRoles=2 isolated=true")
        val device=UiDevice.getInstance(inst)
        val launch=requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        fun control(label:String,seconds:Long=20):UiObject2{
            val deadline=SystemClock.elapsedRealtime()+seconds*1000
            while(SystemClock.elapsedRealtime()<deadline){
                (device.findObject(By.desc(label))?:device.findObject(By.text(label)))?.let{return it}
                SystemClock.sleep(200)
            }
            error("missing control: "+label)
        }
        control("打开侧边栏").click();control("海岸日报").click()
        control("海岸日报首页列表")
        for(i in 0 until 8){if(device.hasObject(By.text("休憩箱")))break;device.swipe(device.displayWidth/2,device.displayHeight*4/5,device.displayWidth/2,device.displayHeight/3,20)}
        val firstCard=control("休憩箱")
        val entered=SystemClock.elapsedRealtime();firstCard.click()
        fun stateOf(label:String,node:android.view.accessibility.AccessibilityNodeInfo?):String?{
            if(node==null)return null
            if(node.contentDescription?.toString()==label)return node.stateDescription?.toString()
            for(i in 0 until node.childCount){stateOf(label,node.getChild(i))?.let{return it}}
            return null
        }
        val failures=mutableListOf<String>()
        fun scene(room:String,phase:String,start:Long,expectCache:Boolean=false,expectFresh:Boolean=false){
            val label="休憩箱画面 "+room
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
            val scaled=if(crop.width==expected.width&&crop.height==expected.height)crop else Bitmap.createScaledBitmap(crop,expected.width,expected.height,true)
            val d=compare(scaled,expected)
            receipt("PRODUCT_REST_HOME_ROUTE room="+room+" phase="+phase+" routeMs="+(SystemClock.elapsedRealtime()-start)+" "+state+" mae="+d.mae+" high="+d.high+" alphaMae="+d.alpha+" viewport="+b.width()+"x"+b.height())
            if(!d.pass())failures.add(room+"/route/"+phase)
            if(scaled!==crop)scaled.recycle();crop.recycle();screen.recycle();expected.recycle()
        }
        scene("living","first_page",entered)
        var start=SystemClock.elapsedRealtime();control("书房").click();scene("study","first_room",start)
        start=SystemClock.elapsedRealtime();control("卧室").click();scene("bedroom","first_room",start)
        start=SystemClock.elapsedRealtime();control("客厅").click();scene("living","cache_revisit",start,true)
        // Switch quickly, leave and reopen using actual product navigation.
        control("书房").click();control("卧室").click();scene("bedroom","rapid_switch",SystemClock.elapsedRealtime())
        val closedBefore=RestHomeRenderCache.closedPages.get()
        control("刷新").click()
        // Wait until the real old frame is removed, not just a generic back click.
        assertTrue(device.wait(Until.gone(By.descContains("休憩箱画面")),6000))
        control("返回海岸日报").click()
        control("海岸日报首页列表")
        assertTrue(device.wait(Until.gone(By.desc("返回海岸日报")),6000))
        assertTrue(device.wait(Until.gone(By.descContains("休憩箱画面")),6000))
        val returned=control("休憩箱",20) // no extra swipe: scroll position must survive return
        assertTrue("page cache actually closed",RestHomeRenderCache.closedPages.get()>closedBefore)
        receipt("PRODUCT_REST_HOME_RETURN homeVisible=true petCardVisible=true cacheClosed="+(RestHomeRenderCache.closedPages.get()-closedBefore))
        start=SystemClock.elapsedRealtime();returned.click();scene("living","reopened",start,expectFresh=true)
        val closeAfter=RestHomeRenderCache.closedPages.get()
        control("返回海岸日报").click();control("海岸日报首页列表")
        assertTrue(device.wait(Until.gone(By.descContains("休憩箱画面")),6000))
        assertTrue("reopened cache disposed",RestHomeRenderCache.closedPages.get()>closeAfter)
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
