package com.elementeracoast.app.feature.daily.resthome

import android.app.Activity
import android.app.Instrumentation
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Instrumentation-only aggregate of the actual product Activity window.
 * No screenshots, text, other packages, or individual frame records are exported. */
internal fun resumedCoastActivity(inst:Instrumentation):Activity?{
    var result:Activity?=null
    inst.runOnMainSync{
        result=ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
            .singleOrNull{it.packageName==inst.targetContext.packageName}
    }
    return result
}
internal class RestHomeWindowFrameSample(private val inst:Instrumentation):Closeable{
    private val thread=HandlerThread("coast-window-frame-sample").apply{start()}
    private val handler=Handler(thread.looper)
    private val window=requireNotNull(resumedCoastActivity(inst)).window
    private val lock=Any()
    private val values=ArrayList<Long>(1024)
    private var callbacks=0
    private var dropped=0
    private var invalid=0
    private var omitted=0
    private var firstDraw=0
    private var deadlineSamples=0
    private var deadlineMisses=0
    private var finished=false
    private val started=SystemClock.elapsedRealtime()
    private var duration=0L
    private val listener=Window.OnFrameMetricsAvailableListener{_,metric,lost->
        synchronized(lock){
            callbacks++;dropped+=lost
            val total=metric.getMetric(FrameMetrics.TOTAL_DURATION)
            if(total<=0L)invalid++ else{
                if(values.size<2048)values.add(total)else omitted++
                if(metric.getMetric(FrameMetrics.FIRST_DRAW_FRAME)==1L)firstDraw++
                if(Build.VERSION.SDK_INT>=31){
                    val deadline=metric.getMetric(FrameMetrics.DEADLINE)
                    if(deadline>0){deadlineSamples++;if(total>deadline)deadlineMisses++}
                }
            }
        }
    }
    init{inst.runOnMainSync{window.addOnFrameMetricsAvailableListener(listener,handler)}}
    override fun close(){
        if(finished)return
        finished=true
        inst.runOnMainSync{window.removeOnFrameMetricsAvailableListener(listener)}
        val drain=CountDownLatch(1);handler.post{drain.countDown()}
        check(drain.await(3,TimeUnit.SECONDS)){"frame metrics callback drain failed"}
        duration=SystemClock.elapsedRealtime()-started
        thread.quitSafely();thread.join(3000)
    }
    fun summary():String{
        close()
        return synchronized(lock){
            val sorted=values.sorted()
            check(sorted.isNotEmpty()){"actual Window FrameMetrics callbacks unavailable"}
            fun percentile(p:Double):Long=if(sorted.isEmpty())0 else sorted[(kotlin.math.ceil(sorted.size*p).toInt()-1).coerceIn(0,sorted.lastIndex)]/1000
            "durationMs="+duration+";callbacks="+callbacks+";samples="+sorted.size+
                ";droppedCallbacks="+dropped+";invalid="+invalid+";omitted="+omitted+
                ";firstDraw="+firstDraw+";p50Us="+percentile(.50)+";p95Us="+percentile(.95)+
                ";maxUs="+(sorted.lastOrNull()?.div(1000)?:0)+";over16667Us="+sorted.count{it>16667000L}+
                ";deadlineSamples="+deadlineSamples+";deadlineMisses="+deadlineMisses
        }
    }
}
