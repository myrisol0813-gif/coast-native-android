package com.elementeracoast.app.feature.shell

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.elementeracoast.app.core.model.RoomType
import kotlinx.coroutines.launch

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun OrbitSheet(selection: String, onSelection: (String) -> Unit, onDismiss: () -> Unit, onRoom: (RoomType) -> Unit) {
    var records by remember { mutableStateOf(false) }
    if (records) { com.elementeracoast.app.feature.records.RecordsSheet { records = false }; return }
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var player by remember { mutableStateOf<WebView?>(null) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(190)) }
    val finish = rememberUpdatedState<(RoomType?) -> Unit> { room ->
        if (!closing) {
            closing = true
            player?.evaluateJavascript("document.querySelector('.ec-mount').dataset.orbitSelection") { encoded ->
                encoded.trim('"').takeIf { it.matches(Regex("[0-2],[0-5],[0-4]")) }?.let(onSelection)
            }
            if (room != null) onRoom(room)
            scope.launch {
                progress.animateTo(0f, tween(145))
                onDismiss()
            }
        }
    }
    Dialog(onDismissRequest = { finish.value(null) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        AndroidView(
            modifier = Modifier.fillMaxSize().graphicsLayer {
                alpha = progress.value
                scaleX = .945f + .055f * progress.value
                scaleY = scaleX
            },
            factory = { context ->
                WebView(context).apply {
                    player = this
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.blockNetworkLoads = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val uri: Uri = request.url
                            if (request.isForMainFrame && uri.scheme == "orbit" && uri.host == "deck") {
                                val action = uri.lastPathSegment
                                if (action == "music") records = true
                                else if (action == "close") finish.value(null)
                                else RoomType.entries.firstOrNull { it.wireValue == action }?.let { finish.value(it) }
                            }
                            return true
                        }
                    }
                    fun asset(name: String) = context.assets.open("orbit/" + name).bufferedReader().use { it.readText() }
                    val html = asset("deck.html").replace("/*DECK_CSS*/", asset("coast-deck.css"))
                        .replace("/*MOTION_CSS*/", asset("coast-motion.css"))
                        .replace("/*DECK_JS*/", asset("coast-deck.js"))
                        .replace("data-orbit-selection=\"0,0,0\"", "data-orbit-selection=\"" + selection + "\"")
                    loadDataWithBaseURL("https://appassets.androidplatform.net/orbit/", html, "text/html", "UTF-8", null)
                }
            },
            onRelease = { it.destroy() },
            update = {}
        )
    }
}
