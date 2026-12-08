package com.elementeracoast.app.validation

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.ceil

@RunWith(AndroidJUnit4::class)
class SyntheticRenderDeviceTest {
    @Test fun measuresGeometricCanvasAndPausesAnimation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(
            Intent(target, SyntheticRenderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as SyntheticRenderActivity
        try {
            SystemClock.sleep(1500)
            activity.resetSamples()
            val initialTicks = activity.ticks.get()
            SystemClock.sleep(5000)
            val ticks = activity.ticks.get() - initialTicks
            val (samples, listenerDrops) = activity.snapshot()
            assertTrue("No actual animation callbacks", ticks > 10)
            assertTrue("No actual window frame metrics", samples.size > 5)
            val durations = samples.map { it.totalNs / 1_000_000.0 }.sorted()
            val draws = samples.map { it.drawNs / 1_000_000.0 }.sorted()
            fun percentile(values: List<Double>, p: Double) = values[(ceil(values.size*p).toInt()-1).coerceIn(0,values.lastIndex)]
            val memory = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
            val display = target.resources.displayMetrics
            instrumentation.runOnMainSync { assertTrue(activity.moveTaskToBack(true)) }
            SystemClock.sleep(1000)
            val pausedTicks = activity.ticks.get()
            SystemClock.sleep(1000)
            assertEquals("Animation continued after activity background", pausedTicks, activity.ticks.get())
            val receipt = "SYNTHETIC_RENDER_ONLY api=${Build.VERSION.SDK_INT} model=${Build.MODEL} " +
                "density=${display.densityDpi} windowPx=${display.widthPixels}x${display.heightPixels} " +
                "frames=${durations.size} animationCallbacks=$ticks totalMedianMs=${percentile(durations,.5)} " +
                "totalP95Ms=${percentile(durations,.95)} totalMaxMs=${durations.last()} " +
                "drawP95Ms=${percentile(draws,.95)} over16_7=${durations.count { it>16.7 }} " +
                "listenerDrops=$listenerDrops processPssKb=${memory.totalPss} pausedCallbacks=0 " +
                "canonicalArt=NOT_MEASURED energy=NOT_MEASURED visualEquivalence=NOT_MEASURED"
            instrumentation.sendStatus(2, Bundle().apply { putString("stream", "\n$receipt\n") })
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }
}
