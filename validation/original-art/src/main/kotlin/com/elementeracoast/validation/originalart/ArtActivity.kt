package com.elementeracoast.validation.originalart
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import kotlin.math.roundToInt

internal data class ArtLayer(val bitmap:Bitmap,val x:Float,val y:Float,val w:Float,val h:Float)
internal class ArtActivity:ComponentActivity(){
    private val layers=mutableStateOf<List<ArtLayer>>(emptyList())
    private val redraw=mutableStateOf(0)
    @Volatile var stage:Rect?=null; private set
    private val metrics=mutableListOf<Pair<Long,Long>>()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val listener=Window.OnFrameMetricsAvailableListener{_,m,_ ->
        synchronized(metrics){metrics.add(m.getMetric(FrameMetrics.TOTAL_DURATION) to m.getMetric(FrameMetrics.DRAW_DURATION))}
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addOnFrameMetricsAvailableListener(listener,Handler(Looper.getMainLooper()))
        setContent{
            Box(Modifier.fillMaxSize()){
                Canvas(Modifier.fillMaxWidth().aspectRatio(400f/380f).onGloballyPositioned{
                    val p=it.positionInWindow();stage=Rect(p.x.roundToInt(),p.y.roundToInt(),p.x.roundToInt()+it.size.width,p.y.roundToInt()+it.size.height)
                }){
                    val tick=redraw.value
                    drawIntoCanvas{c->
                        val canvas=c.nativeCanvas
                        canvas.drawColor(android.graphics.Color.WHITE)
                        val sx=size.width/720f;val sy=size.height/684f
                        for(layer in layers.value)canvas.drawBitmap(layer.bitmap,null,RectF(layer.x*sx,layer.y*sy,(layer.x+layer.w)*sx,(layer.y+layer.h)*sy),paint)
                    }
                    if(tick<0)error("invalid redraw")
                }
            }
        }
    }
    fun show(value:List<ArtLayer>){layers.value=value}
    fun invalidateArt(){redraw.value++}
    fun reset(){synchronized(metrics){metrics.clear()}}
    fun samples()=synchronized(metrics){metrics.toList()}
    override fun onDestroy(){window.removeOnFrameMetricsAvailableListener(listener);super.onDestroy()}
}
