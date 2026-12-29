package com.example.ui

import android.annotation.SuppressLint
import androidx.compose.runtime.saveable.rememberSaveable
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.example.tracker.VideoLinks

@Composable
internal fun VideoPlayerDialog(title: String, artist: String, dark: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    var video by rememberSaveable(title, artist) { mutableStateOf(VideoLinks.lookup(context, artist, title)) }
    var editing by rememberSaveable(title, artist) { mutableStateOf(video == null) }
    var input by rememberSaveable(title, artist) { mutableStateOf("") }
    val autoplay = rememberSaveable(title, artist) { mutableStateOf(true) }
    var generation by remember { mutableIntStateOf(0) }
    var foreground by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        foreground = true
        onPauseOrDispose { foreground = false; autoplay.value = false; generation++ }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val ink = if (dark) Color.White else Color(0xff112436)
        Column(Modifier.padding(12.dp).fillMaxWidth()
            .background(if (dark) Color(0xff13283a) else Color(0xffedf6ff), RoundedCornerShape(26.dp))
            .padding(14.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = ink, maxLines = 1, style = MaterialTheme.typography.titleMedium)
                    Text(artist, color = ink.copy(alpha = .72f), maxLines = 1)
                }
                TextButton(onClick = close) { Text("Close", color = ink) }
            }
            if (editing) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Paste a YouTube or YouTube Music link for this recording. AfterTaste will remember it on this device.",
                        color = ink, modifier = Modifier.padding(vertical = 12.dp))
                    val id = VideoLinks.parse(input)
                    OutlinedTextField(value = input, onValueChange = { input = it.take(4096) },
                        singleLine = true, label = { Text("Video link") },
                        isError = input.isNotBlank() && id == null,
                        modifier = Modifier.fillMaxWidth())
                    Row {
                        Button(enabled = id != null, onClick = {
                            VideoLinks.save(context, artist, title, id, chosen = true)
                            autoplay.value = true
                            video = id
                            editing = false
                        }) { Text("Play") }
                        if (video != null) TextButton(onClick = { editing = false }) { Text("Cancel", color = ink) }
                    }
                }
            } else {
                if (foreground) video?.let { id ->
                    key(id, generation) {
                        YouTubeFrame(id, autoplay.value, Modifier.fillMaxWidth().weight(1f, fill = false))
                    }
                }
                TextButton(onClick = { input = ""; editing = true }) { Text("Change video link", color = ink) }
            }
        }
    }
}

// A separate WebView keeps remote content outside the local Android JavaScript bridge.
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeFrame(id: String, autoplay: Boolean, modifier: Modifier) {
    require(VideoLinks.parse(id) == id)
    // ON_STOP can suspend the frame clock before Compose disposes AndroidView.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val observer = remember { arrayOfNulls<androidx.lifecycle.LifecycleEventObserver>(1) }
    AndroidView(modifier = modifier.height(240.dp), factory = { context ->
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url
                    return request.isForMainFrame || url.scheme != "https" ||
                        url.host !in setOf("www.youtube.com", "www.youtube-nocookie.com", "accounts.google.com")
                }
            }
            val player = this
            val stop = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
                    player.stopLoading()
                    player.loadUrl("about:blank")
                    player.onPause()
                }
            }
            observer[0] = stop
            lifecycle.addObserver(stop)
            val base = "https://${context.packageName}"
            loadDataWithBaseURL("$base/", """
                <!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
                <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; frame-src https://www.youtube.com">
                <style>body{margin:0;background:black}iframe{display:block;position:fixed;inset:0;border:0;width:100%;height:100%}</style>
                <iframe referrerpolicy="strict-origin-when-cross-origin" title="YouTube player" allow="autoplay; encrypted-media"
                src="https://www.youtube.com/embed/$id?playsinline=1&amp;autoplay=${if (autoplay) 1 else 0}&amp;origin=${android.net.Uri.encode(base)}"></iframe>
            """.trimIndent(), "text/html", "utf-8", null)
        }
    }, onRelease = {
        observer[0]?.let(lifecycle::removeObserver)
        it.onPause()
        it.stopLoading()
        it.webChromeClient = null
        it.webViewClient = WebViewClient()
        it.removeAllViews()
        it.destroy()
    })
}
