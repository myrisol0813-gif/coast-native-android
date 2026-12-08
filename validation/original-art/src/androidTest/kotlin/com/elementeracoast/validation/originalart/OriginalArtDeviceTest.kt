package com.elementeracoast.validation.originalart
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

@RunWith(AndroidJUnit4::class)
class OriginalArtDeviceTest {
    private data class Difference(val mae:Double,val high:Double,val alphaMae:Double,val count:Int)
    private fun difference(a:Bitmap,b:Bitmap):Difference{
        assertEquals(b.width,a.width);assertEquals(b.height,a.height)
        val count=a.width*a.height;val x=IntArray(count);val y=IntArray(count)
        a.getPixels(x,0,a.width,0,0,a.width,a.height);b.getPixels(y,0,b.width,0,0,b.width,b.height)
        var sum=0L;var alpha=0L;var severe=0;var foreground=0
        for(i in x.indices){
            val p=x[i];val q=y[i];val pa=Color.alpha(p);val qa=Color.alpha(q)
            if(max(pa,qa)<8)continue
            foreground++;alpha+=abs(pa-qa)
            fun premult(value:Int,a:Int)=(value*a+255*(255-a)+127)/255
            val r=abs(premult(Color.red(p),pa)-premult(Color.red(q),qa))
            val g=abs(premult(Color.green(p),pa)-premult(Color.green(q),qa))
            val b0=abs(premult(Color.blue(p),pa)-premult(Color.blue(q),qa))
            sum+=r+g+b0;if(maxOf(r,g,b0)>36||abs(pa-qa)>36)severe++
        }
        assertTrue("nonempty art",foreground>0)
        return Difference(sum/(foreground*3.0),severe/foreground.toDouble(),alpha/foreground.toDouble(),foreground)
    }
    @Test fun actualMasterRasterAndCompose(){
        val inst=InstrumentationRegistry.getInstrumentation();val assets=inst.context.assets
        fun bytes(path:String)=assets.open("fixtures/"+path).use{it.readBytes()}
        fun bitmap(path:String)=bytes(path).let{requireNotNull(BitmapFactory.decodeByteArray(it,0,it.size))}
        fun receipt(msg:String){inst.sendStatus(2,Bundle().apply{putString("stream","\n"+msg+"\n")})}
        val list=JSONObject(bytes("manifest.json").decodeToString()).getJSONArray("layers")
        val layers=mutableListOf<ArtLayer>();val failures=mutableListOf<String>()
        val timings=mutableListOf<Double>();var filterNative=0.0;var filterBrowser=0.0
        assertEquals("environment",list.getJSONObject(0).getString("id"))
        // Replay the failed first layer via both input paths using the same
        // instrumented device and native engine. The legacy result is evidence,
        // not a fallback; only the new pipeline can satisfy the visual gate.
        val first=list.getJSONObject(0)
        val firstRaw=bytes("0.svg").decodeToString()
        val probe=bytes("probe.svg").decodeToString()
        for(engine in listOf(NativeRaster.CANDIDATE)){
            val simple=NativeRaster.diagnostic(probe,"whole",64,64,"raw",engine)
            receipt("ORIGINAL_ART_ENGINE_PROBE platform=android engine="+engine+" case=normal result="+simple+" site="+NativeRaster.safeSite())
            for(mode in listOf("legacy","raw","prepared")){
                val result=NativeRaster.diagnostic(firstRaw,first.getString("part"),first.getInt("width"),first.getInt("height"),mode,engine)
                receipt("ORIGINAL_ART_REPRO platform=android engine="+engine+" id=environment mode="+mode+" result="+result+" site="+NativeRaster.safeSite())
            }
            assertEquals("small unfiltered control, engine="+engine,"OK",simple)
        }
        val probeBitmap=NativeRaster.draw(probe,"whole",64,64)
        assertEquals(Color.rgb(0x25,0x8a,0xa2),probeBitmap.getPixel(32,32))
        probeBitmap.recycle()
        receipt("ORIGINAL_ART_ENGINE_SELECTED engine=50 reason=fixed_full_svg_backend")
        val overlayIndex=list.length()-1
        assertEquals("overlay",list.getJSONObject(overlayIndex).getString("id"))
        val overlaySource=bytes(overlayIndex.toString()+".svg").decodeToString()
        val overlayMeta=list.getJSONObject(overlayIndex)
        assertEquals("whole",overlayMeta.getString("part"))
        assertEquals(720,overlayMeta.getInt("width"));assertEquals(684,overlayMeta.getInt("height"))
        val plan=requireNotNull(NativeRaster.circlePlan(overlaySource,"whole",720,684))
        assertEquals(6,plan.dots.size)
        assertEquals(1.8,plan.scale,1e-9)
        // The narrow path must never consume an effect it cannot implement.
        for(attribute in listOf("opacity=\".5\"","transform=\"translate(1 1)\"","filter=\"url(#x)\"","stroke=\"#112233\"","display=\"none\"")){
            val altered=overlaySource.replaceFirst("<circle ","<circle "+attribute+" ")
            assertNull("unsupported primitive attribute must use full SVG backend",NativeRaster.circlePlan(altered,"whole",720,684))
        }
        val overlayExpected=bitmap(overlayIndex.toString()+".png")
        val directReference=bitmap("overlay-direct.png")
        val browserParity=difference(directReference,overlayExpected)
        assertEquals("browser SVG versus direct circles",0.0,browserParity.alphaMae,0.0)
        assertEquals("browser direct white-composited RGB",0.0,browserParity.mae,0.0)
        directReference.recycle()
        val oldOverlay=NativeRaster.resvgControl(overlaySource,"whole",720,684)
        val nativeOverlay=plan.draw()
        val resvgDelta=difference(oldOverlay,overlayExpected)
        val circleDelta=difference(nativeOverlay,overlayExpected)
        receipt("ORIGINAL_ART_OVERLAY_DIAG browserDirectAlphaMae="+browserParity.alphaMae+" resvgMae="+resvgDelta.mae+" resvgHigh="+resvgDelta.high+" resvgAlphaMae="+resvgDelta.alphaMae+" canvasMae="+circleDelta.mae+" canvasHigh="+circleDelta.high+" canvasAlphaMae="+circleDelta.alphaMae+" foreground="+circleDelta.count)
        fun alphaStats(b:Bitmap,dot:StaticCircleScene.Dot):String{
            val cx=(dot.cx-plan.x)*plan.scale;val cy=(dot.cy-plan.y)*plan.scale;val radius=dot.r*plan.scale
            val x0=kotlin.math.floor(cx-radius-2).toInt().coerceAtLeast(0);val x1=kotlin.math.ceil(cx+radius+2).toInt().coerceAtMost(b.width-1)
            val y0=kotlin.math.floor(cy-radius-2).toInt().coerceAtLeast(0);val y1=kotlin.math.ceil(cy+radius+2).toInt().coerceAtMost(b.height-1)
            var mass=0L;var count=0;var mx=0.0;var my=0.0
            for(y in y0..y1)for(x in x0..x1){
                val a=Color.alpha(b.getPixel(x,y));mass+=a;if(a>=8)count++
                mx+=(x+.5)*a;my+=(y+.5)*a
            }
            return "mass="+mass+",count="+count+",dx="+(if(mass>0)mx/mass-cx else Double.NaN)+",dy="+(if(mass>0)my/mass-cy else Double.NaN)
        }
        for((i,dot) in plan.dots.withIndex()){
            receipt("ORIGINAL_ART_OVERLAY_DOT index="+i+" browser="+alphaStats(overlayExpected,dot)+" resvg="+alphaStats(oldOverlay,dot)+" canvas="+alphaStats(nativeOverlay,dot))
        }
        overlayExpected.recycle();oldOverlay.recycle();nativeOverlay.recycle()
        for(i in 0 until list.length()){
            val item=list.getJSONObject(i);val id=item.getString("id");val w=item.getInt("width");val h=item.getInt("height")
            val raw=bytes(i.toString()+".svg").decodeToString();val part=item.getString("part")
            val start=SystemClock.elapsedRealtimeNanos()
            receipt("ORIGINAL_ART_BEGIN id="+id+" part="+part+" px="+w+"x"+h)
            val rendered=try{NativeRaster.drawDetailed(raw,part,w,h)}catch(e:Exception){
                val category=e.message?.takeIf{Regex("[A-Z][A-Z0-9_]{2,64}").matches(it)}?:"RASTER_"+e.javaClass.simpleName
                receipt("ORIGINAL_ART_FAILURE id="+id+" part="+part+" category="+category+" site="+NativeRaster.safeSite())
                throw AssertionError("original art raster failed: "+id+"/"+part+" "+category)
            }
            val actual=rendered.bitmap
            assertEquals("expected backend for "+id,if(id=="overlay")"android-skia-circle" else "resvg-0.50.0",rendered.backend)
            val elapsed=(SystemClock.elapsedRealtimeNanos()-start)/1e6;timings.add(elapsed)
            val expected=bitmap(i.toString()+".png");val delta=difference(actual,expected)
            receipt("ORIGINAL_ART_LAYER id="+id+" part="+part+" px="+w+"x"+h+" mae="+delta.mae+" high="+delta.high+" alphaMae="+delta.alphaMae+" foreground="+delta.count+" rasterMs="+elapsed+" backend="+rendered.backend)
            if(delta.mae>8.0||delta.high>.10||delta.alphaMae>8.0)failures.add(id+"/"+part)
            if(i==0){
                val noFilter=try{NativeRaster.draw(raw,part,w,h,false)}catch(e:Exception){
                    val category=e.message?.takeIf{Regex("[A-Z][A-Z0-9_]{2,64}").matches(it)}?:"RASTER_"+e.javaClass.simpleName
                    receipt("ORIGINAL_ART_FAILURE id="+id+" part="+part+" control=unfiltered category="+category+" site="+NativeRaster.safeSite())
                    throw AssertionError("filter control failed: "+category)
                }
                filterNative=difference(actual,noFilter).mae;filterBrowser=difference(expected,bitmap("unfiltered.png")).mae
                noFilter.recycle();receipt("ORIGINAL_ART_FILTER_CONTROL nativeMae="+filterNative+" browserMae="+filterBrowser)
            }
            expected.recycle();layers.add(ArtLayer(actual,item.getDouble("x").toFloat(),item.getDouble("y").toFloat(),item.getDouble("w").toFloat(),item.getDouble("h").toFloat()))
        }
        val activity=inst.startActivitySync(Intent(inst.targetContext,ArtActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ArtActivity
        try{
            inst.runOnMainSync{activity.show(layers)};inst.waitForIdleSync();SystemClock.sleep(800)
            val rect=requireNotNull(activity.stage)
            val shot=Bitmap.createBitmap(rect.width(),rect.height(),Bitmap.Config.ARGB_8888)
            val latch=CountDownLatch(1);var copy=-1
            PixelCopy.request(activity.window,rect,shot,{copy=it;latch.countDown()},Handler(Looper.getMainLooper()))
            assertTrue(latch.await(10,TimeUnit.SECONDS));assertEquals(PixelCopy.SUCCESS,copy)
            val expected=bitmap("room.png")
            val scaled=if(shot.width==expected.width&&shot.height==expected.height)shot else Bitmap.createScaledBitmap(shot,expected.width,expected.height,true)
            val d=difference(scaled,expected)
            receipt("ORIGINAL_ART_COMPOSE width="+rect.width()+" height="+rect.height()+" mae="+d.mae+" high="+d.high+" alphaMae="+d.alphaMae+" layerFailures="+failures.joinToString(","))
            if(d.mae>8.0||d.high>.10||d.alphaMae>8.0)failures.add("compose")
            if(filterBrowser<.05||filterNative<filterBrowser*.35)failures.add("filter-control")
            activity.reset();repeat(90){inst.runOnMainSync{activity.invalidateArt()};SystemClock.sleep(20)};SystemClock.sleep(400)
            val frames=activity.samples().filter{it.first>0}
            fun p95(values:List<Double>):Double{val s=values.sorted();return s[(ceil(s.size*.95).toInt()-1).coerceIn(0,s.lastIndex)]}
            val mem=Debug.MemoryInfo().also{Debug.getMemoryInfo(it)}
            assertTrue("actual Compose redraw frame metrics",frames.size>=10)
            receipt("ORIGINAL_ART_PERF api="+Build.VERSION.SDK_INT+" model="+Build.MODEL+" abi="+Build.SUPPORTED_ABIS.joinToString(",")+" density="+inst.targetContext.resources.displayMetrics.densityDpi+" rasterTotalMs="+timings.sum()+" rasterP95Ms="+p95(timings)+" redrawFrames="+frames.size+" totalP95Ms="+p95(frames.map{it.first/1e6})+" drawP95Ms="+p95(frames.map{it.second/1e6})+" over16_7="+frames.count{it.first>16_700_000}+" pssKb="+mem.totalPss+" firstFullPassAfterProbes=true staticStressRedraw=true animation=NOT_MEASURED energy=NOT_MEASURED")
            assertTrue("reference comparison failures: "+failures.joinToString(),failures.isEmpty())
            receipt("ORIGINAL_ART_SLICE_OK living subset, native raster, Compose pixels, browser reference; not product route or physical device")
        }finally{inst.runOnMainSync{activity.finish()}}
    }
}
