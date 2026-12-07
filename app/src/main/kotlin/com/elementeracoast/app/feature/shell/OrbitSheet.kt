package com.elementeracoast.app.feature.shell

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.elementeracoast.app.core.model.RoomType
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun OrbitSheet(onDismiss: () -> Unit, onRoom: (RoomType) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val finish = rememberUpdatedState<(RoomType?) -> Unit> { room ->
        scope.launch {
            sheet.hide()
            onDismiss()
            if (room != null) onRoom(room)
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(.94f),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.blockNetworkLoads = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val uri: Uri = request.url
                            if (request.isForMainFrame && uri.scheme == "orbit" && uri.host == "deck") {
                                val action = uri.lastPathSegment
                                if (action == "close") finish.value(null)
                                else RoomType.entries.firstOrNull { it.wireValue == action }?.let { finish.value(it) }
                            }
                            return true
                        }
                    }
                    fun asset(name: String) = context.assets.open("orbit/" + name).bufferedReader().use { it.readText() }
                    val html = asset("deck.html").replace("/*DECK_CSS*/", asset("coast-deck.css"))
                        .replace("/*MOTION_CSS*/", asset("coast-motion.css"))
                        .replace("/*DECK_JS*/", asset("coast-deck.js"))
                    loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                }
            },
            onRelease = { it.destroy() },
            update = {}
        )
    }
}
