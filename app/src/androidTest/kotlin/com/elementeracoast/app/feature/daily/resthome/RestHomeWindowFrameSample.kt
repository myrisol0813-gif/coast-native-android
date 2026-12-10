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
    private val stages=linkedMapOf(
        "unknownDelay" to FrameMetrics.UNKNOWN_DELAY_DURATION,
        "input" to FrameMetrics.INPUT_HANDLING_DURATION,
        "animation" to FrameMetrics.ANIMATION_DURATION,
        "layout" to FrameMetrics.LAYOUT_MEASURE_DURATION,
        "draw" to FrameMetrics.DRAW_DURATION,
        "sync" to FrameMetrics.SYNC_DURATION,
        "command" to FrameMetrics.COMMAND_ISSUE_DURATION,
        "swap" to FrameMetrics.SWAP_BUFFERS_DURATION
    ).apply{if(Build.VERSION.SDK_INT>=31)put("gpu",FrameMetrics.GPU_DURATION)}
    private val stageValues=stages.mapValues{ArrayList<Long>(1024)}
    private data class Timed(val vsync:Long,val total:Long,val deadline:Long,val stages:Map<String,Long>)
    private val timeline=ArrayList<Timed>(256)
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
                if(values.size<2048){
                    values.add(total)
                    val vsync=if(Build.VERSION.SDK_INT>=26)metric.getMetric(FrameMetrics.VSYNC_TIMESTAMP) else -1L
                    if(vsync>0)timeline.add(Timed(vsync,total,if(Build.VERSION.SDK_INT>=31)metric.getMetric(FrameMetrics.DEADLINE) else -1L,stages.mapValues{metric.getMetric(it.value)}))
                    for((name,key) in stages){
                        val value=metric.getMetric(key)
                        if(value>=0)stageValues.getValue(name).add(value)
                    }
                }else omitted++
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
    fun phaseSummary(start:Long,end:Long,events:List<RestHomeObservation.Event>):String{
        check(finished);require(end>=start)
        return synchronized(lock){
            val frames=timeline.filter{it.vsync>=start&&it.vsync<end}
            fun pct(raw:List<Long>,p:Double):String{
                val sorted=raw.filter{it>=0}.sorted()
                return if(sorted.isEmpty())"NA" else (sorted[(kotlin.math.ceil(sorted.size*p).toInt()-1).coerceIn(0,sorted.lastIndex)]/1000).toString()
            }
            val rasters=events.filter{it.stage=="MOTION_RASTER"}.map{e->
                val f=e.detail.split(';').associate{it.substringBefore('=') to it.substringAfter('=')}
                Triple(e.nano-f.getValue("totalUs").toLong()*1000,e.nano,f.getValue("hit")=="1")
            }
            fun overlap(frame:Timed,hit:Boolean)=rasters.any{it.third==hit&&it.first<frame.vsync+frame.total&&it.second>frame.vsync}
            val long=frames.filter{it.total>16667000L}
            val durations=frames.map{it.total}
            "durationUs="+(end-start)/1000+";samples="+frames.size+";timestamped="+timeline.size+";allValid="+values.size+
                ";p50Us="+pct(durations,.5)+";p95Us="+pct(durations,.95)+";maxUs="+(durations.maxOrNull()?.div(1000)?.toString()?:"NA")+
                ";over16667Us="+long.size+";deadlineSamples="+frames.count{it.deadline>0}+";deadlineMisses="+frames.count{it.deadline>0&&it.total>it.deadline}+
                ";overlapHit="+frames.count{overlap(it,true)}+";overlapMiss="+frames.count{overlap(it,false)}+
                ";longOverlapHit="+long.count{overlap(it,true)}+";longOverlapMiss="+long.count{overlap(it,false)}+
                ";longNoRasterOverlap="+long.count{!overlap(it,true)&&!overlap(it,false)}+
                stages.keys.joinToString(""){name->val raw=frames.mapNotNull{it.stages[name]};";"+name+"P50Us="+pct(raw,.5)+";"+name+"P95Us="+pct(raw,.95)}
        }
    }
    fun summary(allowEmpty:Boolean=false):String{
        close()
        return synchronized(lock){
            val sorted=values.sorted()
            check(allowEmpty||sorted.isNotEmpty()){"actual Window FrameMetrics callbacks unavailable"}
            fun percentile(list:List<Long>,p:Double):String=if(list.isEmpty())"NA" else (list[(kotlin.math.ceil(list.size*p).toInt()-1).coerceIn(0,list.lastIndex)]/1000).toString()
            "durationMs="+duration+";callbacks="+callbacks+";samples="+sorted.size+
                ";droppedCallbacks="+dropped+";invalid="+invalid+";omitted="+omitted+
                ";firstDraw="+firstDraw+";p50Us="+percentile(sorted,.50)+";p95Us="+percentile(sorted,.95)+
                ";maxUs="+(sorted.lastOrNull()?.div(1000)?.toString()?:"NA")+";over16667Us="+sorted.count{it>16667000L}+
                ";deadlineSamples="+deadlineSamples+";deadlineMisses="+deadlineMisses+
                stageValues.entries.joinToString(""){(name,raw)->
                    val sortedStage=raw.sorted()
                    ";"+name+"N="+sortedStage.size+";"+name+"P50Us="+percentile(sortedStage,.50)+";"+name+"P95Us="+percentile(sortedStage,.95)
                }
        }
    }
}
