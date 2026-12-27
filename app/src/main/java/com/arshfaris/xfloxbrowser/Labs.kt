package com.arshfaris.xfloxbrowser

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.view.MotionEvent
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs

object Labs {
    var hint by mutableStateOf("")
    var eyeCare by mutableStateOf(false)
    var scroll by mutableIntStateOf(0)
}

// Watches touches without taking them: swipe up past the end of a page to refresh
@SuppressLint("ViewConstructor")
class RefreshFrame(c: Context, private val enabled: () -> Boolean, private val web: () -> WebView) : FrameLayout(c) {
    private val dp = c.resources.displayMetrics.density
    private var x0 = 0f
    private var y0 = 0f
    private var armed = false
    private var need = 0f

    init { isNestedScrollingEnabled = true }

    private fun ready(e: MotionEvent) = armed && y0 - e.y > need && y0 - e.y > 2 * abs(e.x - x0) && !web().canScrollVertically(1)

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x; y0 = e.y
                val w = web()
                val atEnd = !w.canScrollVertically(1)
                // A page that never scrolls (maps, chat apps) needs a long swipe from the very bottom
                val scrolled = w.canScrollVertically(-1)
                armed = enabled() && atEnd && (scrolled || e.y > height * .85f)
                need = (if (scrolled) 120 else 220) * dp
            }
            MotionEvent.ACTION_POINTER_DOWN -> { armed = false; Labs.hint = ""; parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> if (armed) Labs.hint =
                if (ready(e)) "⟳ छोड़ें — रिफ्रेश होगा" else if (y0 - e.y > 40 * dp) "↑ और ऊपर खींचें" else ""
            MotionEvent.ACTION_UP -> { if (ready(e)) web().reload(); armed = false; Labs.hint = "" }
            MotionEvent.ACTION_CANCEL -> { armed = false; Labs.hint = "" }
        }
        return super.dispatchTouchEvent(e)
    }
}

@Composable
fun BoxScope.LabsOverlay(b: Browser) {
    if (b.tab.home) return
    if (Labs.eyeCare) Box(Modifier.matchParentSize().background(Color(0x30FF8A00)))
    if (Labs.hint.isNotEmpty()) Text(Labs.hint, Modifier.align(Alignment.BottomCenter).padding(16.dp)
        .background(Ink).padding(14.dp, 8.dp), color = Cyan)
    if (Labs.scroll > 0) {
        LaunchedEffect(Labs.scroll) { while (true) { delay(30); b.tab.web.scrollBy(0, Labs.scroll) } }
        SmallFloatingActionButton({ Labs.scroll = 0 }, Modifier.align(Alignment.BottomStart).padding(12.dp)) { Text("⏸") }
    }
}

private val TRACKERS = listOf("fbclid", "gclid", "igshid", "msclkid", "mc_eid", "yclid", "dclid")

fun cleanLink(url: String): String {
    val u = Uri.parse(url)
    if (!u.isHierarchical || u.encodedQuery == null) return url
    val keep = u.encodedQuery!!.split('&').filter { p -> p.substringBefore('=').let { !it.startsWith("utm_") && it !in TRACKERS } }
    return u.buildUpon().encodedQuery(keep.joinToString("&").ifEmpty { null }).build().toString()
}

@Composable
fun LabsSheet(b: Browser, done: () -> Unit) {
    val c = LocalContext.current
    val prefs = remember { c.getSharedPreferences("dev", 0) }
    var notes by remember { mutableStateOf(prefs.getString("notes", "")!!) }
    val t = b.tab
    fun js(code: String) { if (t.home) b.toast("पहले कोई पेज खोलें") else t.web.evaluateJavascript(code, null) }
    @Composable
    fun line(label: String, action: () -> Unit) = Text(label, Modifier.fillMaxWidth().padding(vertical = 3.dp).glass().clickable { action() }.padding(14.dp, 11.dp))
    androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 520.dp).padding(horizontal = 16.dp)) {
        item {
            Text("🧰 Xflox Tools", fontSize = 20.sp, color = Cyan)
            line("👁 Eye care (पीली रोशनी)" + if (Labs.eyeCare) "  ● On" else "") { Labs.eyeCare = !Labs.eyeCare }
            line("📜 Auto scroll: धीमा") { if (!t.home) { Labs.scroll = 1; done() } }
            line("📜 Auto scroll: तेज़") { if (!t.home) { Labs.scroll = 4; done() } }
            Text("🎬 Video speed", Modifier.padding(top = 8.dp), color = Gold)
            Row {
                listOf("0.5", "1", "1.5", "2", "3").forEach { r -> Btn("${r}x") { js("document.querySelectorAll('video,audio').forEach(v=>v.playbackRate=$r)") } }
            }
            line("⬆ पेज के सबसे ऊपर") { js("window.scrollTo(0,0)"); done() }
            line("⬇ पेज के सबसे नीचे") { js("window.scrollTo(0,document.documentElement.scrollHeight)"); done() }
            line("✏ पेज का text बदलें (on/off)") { js("document.designMode=document.designMode==='on'?'off':'on'"); done() }
            line("🔗 साफ़ link copy करें (tracking हटाकर)") {
                c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("link", cleanLink(t.url)))
                b.toast("Copied"); done()
            }
            line("♻ Hard refresh (cache हटाकर)") { t.web.clearCache(true); t.web.reload(); done() }
            OutlinedTextField(notes, { notes = it; prefs.edit().putString("notes", it).apply() },
                Modifier.fillMaxWidth().padding(vertical = 8.dp), label = { Text("📒 Quick notes") }, minLines = 3)
        }
    }
}
