package com.elementeracoast.app.feature.daily.resthome

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.elementeracoast.app.BuildConfig
import com.elementeracoast.app.core.auth.AndroidKeystoreAuthStore
import com.elementeracoast.app.core.network.CoastApiConfig
import com.elementeracoast.app.core.model.RestHomeContract
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.max

@RunWith(AndroidJUnit4::class)
class OfflineTrialDeviceTest{
    @Test fun ordinaryLauncherThreeRooms(){
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        require(BuildConfig.REST_HOME_OFFLINE_TRIAL&&context.packageName=="com.elementeracoast.app.resthometrial")
        assertEquals(PackageManager.PERMISSION_DENIED,context.checkSelfPermission(android.Manifest.permission.INTERNET))
        assertEquals("https://offline.invalid",BuildConfig.COAST_API_BASE_URL)
        assertFalse(BuildConfig.LOCAL_DREAM_EXECUTION_ENABLED)
        assertFalse(BuildConfig.LOCAL_DREAM_PLAN_EXECUTION_ENABLED)
        assertTrue(runCatching{CoastApiConfig.production()}.isFailure)
        assertTrue(runCatching{CoastApiConfig("https://offline.invalid")}.isFailure)
        assertNull(AndroidKeystoreAuthStore(context).load())
        val device=UiDevice.getInstance(inst)
        val launch=requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        assertTrue(requireNotNull(launch.component).className.endsWith(".OfflineTrialActivity"))
        val art=RestHomeArtwork(context)
        val store=RestHomeHouseholds.production(context,art.catalog)
        val fixture=inst.context.assets.open("rest-home-product/household.json").bufferedReader().use{RestHomeContract.decode(art.catalog,it.readText())}
        // Never write from instrumentation. The ordinary launcher must create the document.
        assertNull(runBlocking{store.read()})
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        fun receipt(s:String){inst.sendStatus(2,Bundle().apply{putString("stream","\n"+s+"\n")})}
        fun control(label:String,seconds:Long=20):UiObject2{
            val end=SystemClock.elapsedRealtime()+seconds*1000
            while(SystemClock.elapsedRealtime()<end){
                (device.findObject(By.desc(label))?:device.findObject(By.text(label)))?.let{return it}
                SystemClock.sleep(200)
            }
            error("trial missing expected control: "+label)
        }
        fun state(label:String,node:android.view.accessibility.AccessibilityNodeInfo?):String?{
            if(node==null)return null
            if(node.contentDescription?.toString()==label)return node.stateDescription?.toString()
            for(i in 0 until node.childCount)state(label,node.getChild(i))?.let{return it}
            return null
        }
        fun room(id:String,layers:Int,fresh:Boolean){
            val label="休憩箱画面 "+id
            val scene=control(label,90)
            val s=requireNotNull(state(label,inst.uiAutomation.rootInActiveWindow))
            assertTrue(s.contains("layers="+layers+";actors=2;"))
            if(fresh)assertTrue(s.contains(";hits=0;misses="+layers+";"))
            device.waitForIdle()
            val bounds=scene.visibleBounds
            val shot=requireNotNull(inst.uiAutomation.takeScreenshot())
            val crop=Bitmap.createBitmap(shot,bounds.left,bounds.top,bounds.width(),bounds.height())
            val expected=inst.context.assets.open("rest-home-product/"+id+"/room.png").use{requireNotNull(BitmapFactory.decodeStream(it))}
            val actual=if(crop.width==expected.width&&crop.height==expected.height)crop else Bitmap.createScaledBitmap(crop,expected.width,expected.height,true)
            val n=actual.width*actual.height;val a=IntArray(n);val b=IntArray(n)
            actual.getPixels(a,0,actual.width,0,0,actual.width,actual.height)
            expected.getPixels(b,0,expected.width,0,0,expected.width,expected.height)
            var sum=0L;var alpha=0L;var severe=0;var foreground=0
            for(i in a.indices){
                val p=a[i];val q=b[i];val pa=Color.alpha(p);val qa=Color.alpha(q)
                if(max(pa,qa)<8)continue
                foreground++;alpha+=abs(pa-qa)
                fun white(v:Int,vAlpha:Int)=(v*vAlpha+255*(255-vAlpha)+127)/255
                val r=abs(white(Color.red(p),pa)-white(Color.red(q),qa))
                val g=abs(white(Color.green(p),pa)-white(Color.green(q),qa))
                val blue=abs(white(Color.blue(p),pa)-white(Color.blue(q),qa))
                sum+=r+g+blue;if(maxOf(r,g,blue)>36||abs(pa-qa)>36)severe++
            }
            assertTrue(foreground>0)
            val mae=sum/(foreground*3.0);val high=severe/foreground.toDouble();val alphaMae=alpha/foreground.toDouble()
            assertTrue("trial actual window pixel gate",mae<=8&&high<=.10&&alphaMae<=8)
            receipt("OFFLINE_TRIAL_ROOM room="+id+" layers="+layers+" mae="+mae+" high="+high+" alphaMae="+alphaMae)
            if(actual!==crop)actual.recycle();crop.recycle();shot.recycle();expected.recycle()
        }
        room("living",19,true)
        assertEquals(fixture,runBlocking{store.read()})
        control("书房").click();room("study",20,true)
        control("卧室").click();room("bedroom",17,true)
        val close=RestHomeRenderCache.closedPages.get()
        control("离开休憩箱").click()
        control("进入休憩箱")
        assertTrue(device.wait(Until.gone(By.descContains("休憩箱画面")),6000))
        assertTrue(RestHomeRenderCache.closedPages.get()>close)
        control("进入休憩箱").click();room("living",19,true)
        assertEquals(fixture,runBlocking{store.read()})
        receipt("OFFLINE_TRIAL_ORDINARY_LAUNCH_OK localFixture=true productionBlocked=true rooms=3 cacheReopened=true")
    }
}
