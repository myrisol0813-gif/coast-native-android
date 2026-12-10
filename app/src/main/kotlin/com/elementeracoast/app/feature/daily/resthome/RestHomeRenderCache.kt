package com.elementeracoast.app.feature.daily.resthome

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.LruCache
import com.elementeracoast.app.core.model.RestHomeContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.jsonObject

/** Retain only bounded, actual-density static layer pixels in memory.
 * A native render already inside JNI finishes one layer; cancellation prevents
 * its result or any subsequent layer from being published to a departed page. */
internal class RestHomeRenderCache(private val art:RestHomeArtwork){
    private data class Key(val path:String,val part:String,val w:Int,val h:Int,
        val appearance:RestHomeContract.Appearance?,val pose:String?,val colors:Map<String,String> = emptyMap(),val propId:String?=null,val motionMillis:Int?=null,val privateBadge:PrivateBadge?=null)
    private val cache=object:LruCache<Key,Bitmap>(48*1024*1024){
        override fun sizeOf(key:Key,value:Bitmap)=value.allocationByteCount
    }
    // At most one verified, phase-invariant painted source per page.
    // Snake geometry is phase-dependent and never takes this path.
    private data class MotionSource(val key:Key,val source:String)
    private var motionSource:MotionSource?=null
    private var closed=false
    private val lock=Any()
    data class Layer(val plan:RestHomeArtwork.PaintLayer,val bitmap:Bitmap)
    data class Frame(val plan:RestHomeArtwork.PaintPlan,val layers:List<Layer>,val hits:Int,val misses:Int,val elapsedMs:Long,
        val planNanos:Long,val paintNanos:Long,val queueNanos:Long,val timings:NativeRaster.Timings,val cacheBytes:Int){
        fun metrics()="planMs="+planNanos/1e6+";sourcePaintMs="+paintNanos/1e6+";queueMs="+queueNanos/1e6+
            ";"+timings.summary()+";cacheBytes="+cacheBytes
    }
    fun close(){synchronized(lock){
        if(!closed){closed=true;motionSource=null;cache.evictAll();check(cache.size()==0);closedPages.incrementAndGet()}
    }}
    internal fun retainedBytes():Int=synchronized(lock){cache.size()}
    suspend fun render(room:String,household:RestHomeContract.Household?,width:Int,modelPresent:Boolean=true,layout:List<RestHomeContract.Instance>?=null,humanAnchor:Pair<String,String>?=null,modelAnchor:Pair<String,String>?=null,onProgress:(String,Int)->Unit={_,_->}):Frame=withContext(Dispatchers.Default){
        val start=SystemClock.elapsedRealtimeNanos()
        val plan=art.plan(room,household,modelPresent,layout,humanAnchor,modelAnchor)
        val planNanos=SystemClock.elapsedRealtimeNanos()-start
        require(width in 1..2048){"当前画布宽度超出原生栅格限制。"}
        val density=width/plan.width
        val layers=mutableListOf<Layer>();var hits=0;var misses=0
        var paintNanos=0L;var queueNanos=0L;var timings=NativeRaster.Timings()
        for((index,layer) in plan.layers.withIndex()){
            currentCoroutineContext().ensureActive()
            val w=(layer.width*density).roundToInt().coerceAtLeast(1)
            val h=(layer.height*density).roundToInt().coerceAtLeast(1)
            require(w<=2048&&h<=2048){"图层尺寸超出原生栅格限制。"}
            val badge=layer.actor?.appearance?.let(art::privateBadge)
            val key=Key(layer.path,layer.part,w,h,layer.actor?.appearance,layer.actor?.pose,layer.colors,privateBadge=badge)
            val cached=synchronized(lock){check(!closed);cache.get(key)}
            val bitmap=if(cached!=null){hits++;cached}else{
                misses++
                onProgress("LAYER_QUEUE",index)
                val queued=SystemClock.elapsedRealtimeNanos()
                val rendered=renderer.withLock{
                    queueNanos+=SystemClock.elapsedRealtimeNanos()-queued
                    currentCoroutineContext().ensureActive()
                    onProgress("LAYER_SOURCE",index)
                    val p=SystemClock.elapsedRealtimeNanos()
                    val source=art.paint(layer,badge)
                    paintNanos+=SystemClock.elapsedRealtimeNanos()-p
                    onProgress("LAYER_NATIVE",index)
                    NativeRaster.drawDetailed(source,layer.part,w,h,privateBadge=badge)
                }
                val drawn=rendered.bitmap
                timings+=rendered.timings
                // This newly created bitmap is not shared until the cache insert.
                try{
                    currentCoroutineContext().ensureActive()
                    synchronized(lock){
                        if(closed)throw CancellationException("rest home cache closed")
                        cache.put(key,drawn)
                    }
                }catch(e:CancellationException){drawn.recycle();throw e}
                drawn
            }
            layers.add(Layer(layer,bitmap))
            onProgress("LAYER_DONE",index)
        }
        currentCoroutineContext().ensureActive()
        Frame(plan,layers,hits,misses,(SystemClock.elapsedRealtimeNanos()-start)/1_000_000,planNanos,paintNanos,queueNanos,timings,retainedBytes())
    }
    /** Actual pixel-density wardrobe and thumbnail rendering, sharing the
     * same original renderer and bounded page cache as the room. */
    suspend fun preview(a:RestHomeContract.Appearance,pose:String,width:Int,height:Int,propId:String?=null,motionMillis:Int?=null,privateBadge:PrivateBadge?=art.privateBadge(a)):Bitmap=withContext(Dispatchers.Default){
        require(motionMillis==null||motionMillis in 0..3000&&motionMillis%125==0)
        require(width in 1..2048&&height in 1..2048)
        val visual=a.copy(id="preview",name="preview")
        val key=Key(art.bodies.getValue(a.bodyId).str("file"),"whole",width,height,visual,pose,propId=propId,motionMillis=motionMillis,privateBadge=privateBadge)
        val observing=motionMillis!=null&&RestHomeObservation.enabled
        val queued=if(observing)System.nanoTime() else 0L
        renderer.withLock{
            val began=if(observing)System.nanoTime() else 0L
            synchronized(lock){check(!closed);cache.get(key)}?.let{
                if(observing)RestHomeObservation.record(0,"none","MOTION_RASTER","phase="+motionMillis+";hit=1;sourceHit=0;queueUs="+(began-queued)/1000+";paintUs=0;prepareUs=0;jniUs=0;decodeUs=0;totalUs="+(System.nanoTime()-queued)/1000+";cacheBytes="+retainedBytes())
                return@withLock it
            }
            currentCoroutineContext().ensureActive()
            val sourceKey=if(motionMillis!=null&&art.bodies.getValue(a.bodyId).getValue("config").jsonObject.str("kind")!="snake")key.copy(motionMillis=0) else null
            val previous=if(sourceKey!=null)synchronized(lock){check(!closed);motionSource?.takeIf{it.key==sourceKey}?.source}else null
            val source=previous?:art.paintAppearance(visual,pose,propId,motionMillis,privateBadge).also{paintedSource->
                if(sourceKey!=null&&paintedSource.length<=131072)synchronized(lock){
                    if(closed)throw CancellationException("rest home cache closed")
                    motionSource=MotionSource(sourceKey,paintedSource)
                }
            }
            val painted=if(observing)System.nanoTime() else 0L
            val rendered=NativeRaster.drawDetailed(source,"whole",width,height,motionMillis=motionMillis,privateBadge=privateBadge)
            val bitmap=rendered.bitmap
            try{
                currentCoroutineContext().ensureActive()
                synchronized(lock){
                    if(closed)throw CancellationException("rest home cache closed")
                    cache.put(key,bitmap)
                }
            }catch(e:CancellationException){bitmap.recycle();throw e}
            if(observing)RestHomeObservation.record(0,"none","MOTION_RASTER","phase="+motionMillis+";hit=0;sourceHit="+(if(previous!=null)1 else 0)+";queueUs="+(began-queued)/1000+";paintUs="+(painted-began)/1000+";prepareUs="+rendered.timings.prepare/1000+";jniUs="+rendered.timings.jni/1000+";decodeUs="+rendered.timings.decode/1000+";totalUs="+(System.nanoTime()-queued)/1000+";cacheBytes="+retainedBytes())
            bitmap
        }
    }
    suspend fun interactionIcon(name:String,pixels:Int):Bitmap=withContext(Dispatchers.Default){
        require(pixels in 1..256)
        val key=Key("interaction/"+name,"whole",pixels,pixels,null,null)
        renderer.withLock{
            synchronized(lock){check(!closed);cache.get(key)}?.let{return@withLock it}
            val b=NativeRaster.drawDetailed(art.interaction(name),"whole",pixels,pixels).bitmap
            try{currentCoroutineContext().ensureActive();synchronized(lock){if(closed)throw CancellationException("rest home cache closed");cache.put(key,b)}}
            catch(e:CancellationException){b.recycle();throw e}
            b
        }
    }
    companion object{
        private val renderer=Mutex()
        // Lifetime count only, no retained page, image, ID, or user content.
        internal val closedPages=AtomicLong()
    }
}
