package com.arshfaris.xfloxbrowser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object Pdf {
    var uri by mutableStateOf<Uri?>(null)
}

private class Doc(c: Context, uri: Uri) {
    private val file: ParcelFileDescriptor = c.contentResolver.openFileDescriptor(uri, "r")!!
    private val pdf = PdfRenderer(file)
    private val lock = Mutex()
    private var closed = false
    val pages = pdf.pageCount

    // PdfRenderer allows one open page at a time
    suspend fun render(n: Int, width: Int): Bitmap? = lock.withLock {
        if (closed) return@withLock null
        pdf.openPage(n).use { p ->
            val height = (width.toLong() * p.height / p.width).toInt().coerceIn(1, 4096)
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                it.eraseColor(android.graphics.Color.WHITE)
                p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
        }
    }

    suspend fun close() = lock.withLock { closed = true; pdf.close(); file.close() }
}

@Composable
fun PdfScreen() {
    val uri = Pdf.uri ?: return
    val c = LocalContext.current
    BackHandler { Pdf.uri = null }
    val doc = remember(uri) { runCatching { Doc(c, uri) } }
    DisposableEffect(uri) {
        onDispose { doc.getOrNull()?.let { d -> kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { d.close() } } }
    }
    var zoom by remember(uri) { mutableFloatStateOf(1f) }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Btn("✕") { Pdf.uri = null }
                Text("PDF  ${doc.getOrNull()?.pages ?: 0} pages", Modifier.weight(1f))
                Btn("−") { zoom = (zoom - .5f).coerceAtLeast(1f) }
                Btn("+") { zoom = (zoom + .5f).coerceAtMost(4f) }
            }
            val d = doc.getOrNull()
            if (d == null) Text("यह PDF नहीं खुल सकी (password वाली या ख़राब फ़ाइल)", Modifier.padding(24.dp))
            else BoxWithConstraints(Modifier.fillMaxSize().background(Color.DarkGray)) {
                val screen = constraints.maxWidth
                val width = maxWidth
                val sharp = if (zoom > 1.4f) 2 else 1
                LazyColumn(Modifier.fillMaxHeight()
                    .pointerInput(uri) {
                        // Only two-finger touches are taken, so one finger still scrolls
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val e = awaitPointerEvent(PointerEventPass.Initial)
                                if (e.changes.count { it.pressed } >= 2) {
                                    zoom = (zoom * e.calculateZoom()).coerceIn(1f, 4f)
                                    e.changes.forEach { it.consume() }
                                }
                            } while (e.changes.any { it.pressed })
                        }
                    }
                    .horizontalScroll(rememberScrollState()).width(width * zoom)) {
                    items(d.pages) { n ->
                        val page by produceState<Bitmap?>(null, n, sharp) {
                            value = withContext(Dispatchers.IO) { runCatching { d.render(n, screen * sharp) }.getOrNull() }
                        }
                        val image = page
                        if (image != null) Image(image.asImageBitmap(), "Page ${n + 1}", Modifier.fillMaxWidth().padding(bottom = 6.dp), contentScale = ContentScale.FillWidth)
                        else Box(Modifier.fillMaxWidth().height(400.dp), Alignment.Center) { CircularProgressIndicator() }
                    }
                }
            }
        }
    }
}
