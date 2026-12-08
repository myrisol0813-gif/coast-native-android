package com.elementeracoast.app.validation

import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.isActive
import kotlin.math.sin

/** Debug-only geometric fixture. No app data, artwork, accounts, network, or credentials. */
class SyntheticRenderActivity : ComponentActivity() {
    data class Sample(val totalNs: Long, val drawNs: Long)
    private val phase = mutableFloatStateOf(0f)
    private val active = mutableStateOf(false)
    val ticks = AtomicInteger()
    private val samples = ArrayList<Sample>()
    private var listenerDrops = 0L
    private lateinit var metricsThread: HandlerThread
    private val metricListener = Window.OnFrameMetricsAvailableListener { _, frame, dropped ->
        val total = frame.getMetric(FrameMetrics.TOTAL_DURATION)
        val draw = frame.getMetric(FrameMetrics.DRAW_DURATION)
        synchronized(samples) {
            listenerDrops += dropped
            if (total >= 0 && draw >= 0 && samples.size < 4000) samples.add(Sample(total, draw))
        }
    }
    private val curve = Path().apply {
        moveTo(-32f, 8f); cubicTo(-60f, -42f, 40f, -56f, 32f, 8f)
        cubicTo(28f, 40f, -12f, 40f, -32f, 8f); close()
    }
    private val ink = Brush.linearGradient(listOf(Color(0xff446c86), Color(0xffe0ad61)), Offset(-45f,-45f), Offset(45f,45f))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        metricsThread = HandlerThread("SyntheticFrameMetrics").apply { start() }
        window.addOnFrameMetricsAvailableListener(metricListener, Handler(metricsThread.looper))
        setContent {
            val running = active.value
            LaunchedEffect(running) {
                if (running) {
                    var start = 0L
                    while (isActive) withFrameNanos { now ->
                        if (start == 0L) start = now
                        phase.floatValue = ((now - start) / 1_000_000_000.0).toFloat()
                        ticks.incrementAndGet()
                    }
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                // Read frame state only here, not in composition.
                val time = phase.floatValue
                drawRect(Color(0xfff3e9d7))
                scale(size.width / 360f, size.height / 640f, Offset.Zero) {
                    for (row in 0..5) for (column in 0..3) {
                        drawRoundRect(Color(0xffc7b6a1), Offset(12f+column*88f, 18f+row*88f), Size(78f,72f))
                    }
                    for (index in 0..1) {
                        translate(110f+index*140f, 330f) {
                            rotate(sin(time*2f+index)*12f, Offset.Zero) {
                                drawPath(curve, ink)
                                drawCircle(Color(0xffefe2c6), 11f, Offset(30f,-25f))
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() { super.onResume(); active.value = true }
    override fun onPause() { active.value = false; super.onPause() }
    override fun onDestroy() {
        window.removeOnFrameMetricsAvailableListener(metricListener)
        metricsThread.quitSafely()
        super.onDestroy()
    }
    fun resetSamples() = synchronized(samples) { samples.clear(); listenerDrops = 0 }
    fun snapshot() = synchronized(samples) { samples.toList() to listenerDrops }
}
