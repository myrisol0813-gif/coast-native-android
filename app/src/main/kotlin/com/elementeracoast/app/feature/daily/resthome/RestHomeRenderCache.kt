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

/** Retain only bounded, actual-density static layer pixels in memory.
 * A native render already inside JNI finishes one layer; cancellation prevents
 * its result or any subsequent layer from being published to a departed page. */
internal class RestHomeRenderCache(private val art:RestHomeArtwork){
    private data class Key(val path:String,val part:String,val w:Int,val h:Int,
        val appearance:RestHomeContract.Appearance?,val pose:String?)
    private val cache=object:LruCache<Key,Bitmap>(48*1024*1024){
        override fun sizeOf(key:Key,value:Bitmap)=value.allocationByteCount
    }
    private var closed=false
    private val lock=Any()
    data class Layer(val plan:RestHomeArtwork.PaintLayer,val bitmap:Bitmap)
    data class Frame(val plan:RestHomeArtwork.PaintPlan,val layers:List<Layer>,val hits:Int,val misses:Int,val elapsedMs:Long)
    fun close(){synchronized(lock){closed=true;cache.evictAll()}}
    suspend fun render(room:String,household:RestHomeContract.Household?,width:Int):Frame=withContext(Dispatchers.Default){
        val start=SystemClock.elapsedRealtime()
        val plan=art.plan(room,household)
        require(width in 1..2048){"当前画布宽度超出原生栅格限制。"}
        val density=width/plan.width
        val layers=mutableListOf<Layer>();var hits=0;var misses=0
        for(layer in plan.layers){
            currentCoroutineContext().ensureActive()
            val w=(layer.width*density).roundToInt().coerceAtLeast(1)
            val h=(layer.height*density).roundToInt().coerceAtLeast(1)
            require(w<=2048&&h<=2048){"图层尺寸超出原生栅格限制。"}
            val key=Key(layer.path,layer.part,w,h,layer.actor?.appearance,layer.actor?.pose)
            val cached=synchronized(lock){check(!closed);cache.get(key)}
            val bitmap=if(cached!=null){hits++;cached}else{
                misses++
                val drawn=renderer.withLock{
                    currentCoroutineContext().ensureActive()
                    NativeRaster.draw(art.paint(layer),layer.part,w,h)
                }
                currentCoroutineContext().ensureActive()
                synchronized(lock){check(!closed);cache.put(key,drawn)}
                drawn
            }
            layers.add(Layer(layer,bitmap))
        }
        currentCoroutineContext().ensureActive()
        Frame(plan,layers,hits,misses,SystemClock.elapsedRealtime()-start)
    }
    companion object{private val renderer=Mutex()}
}
