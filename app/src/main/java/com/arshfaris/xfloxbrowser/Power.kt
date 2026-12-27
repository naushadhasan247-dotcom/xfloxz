package com.arshfaris.xfloxbrowser

import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

private fun zooms(w: WebView) = w.context.getSharedPreferences("zoom", 0)
private fun site(w: WebView) = Uri.parse(w.url ?: "").host ?: ""

// Restores the saved zoom for this site and unlocks pinch zoom where a site blocks it
fun applyZoom(w: WebView) {
    val z = zooms(w).getInt(site(w), 100)
    w.evaluateJavascript("document.documentElement.style.zoom='${z}%';document.querySelectorAll('meta[name=viewport]').forEach(m=>{if(/user-scalable\\s*=\\s*(no|0)|maximum-scale/.test(m.content))m.content=m.content.replace(/user-scalable\\s*=\\s*(no|0)/,'user-scalable=yes').replace(/maximum-scale\\s*=\\s*[\\d.]+/,'maximum-scale=5')})", null)
}

private fun mouse(w: WebView, action: Int, x: Float, y: Float, button: Int = 0, scroll: Float = 0f) {
    val now = SystemClock.uptimeMillis()
    val p = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
    val c = MotionEvent.PointerCoords().also { it.x = x; it.y = y; it.pressure = 1f; it.size = 1f; it.setAxisValue(MotionEvent.AXIS_VSCROLL, scroll) }
    val e = MotionEvent.obtain(now, now, action, 1, arrayOf(p), arrayOf(c), 0, button, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
    if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP) w.dispatchTouchEvent(e) else w.dispatchGenericMotionEvent(e)
    e.recycle()
}

private fun Browser.click(button: Int) {
    mouse(tab.web, MotionEvent.ACTION_DOWN, cx, cy, button)
    mouse(tab.web, MotionEvent.ACTION_UP, cx, cy)
}

private fun key(w: WebView, code: Int, meta: Int) {
    val now = SystemClock.uptimeMillis()
    w.requestFocus()
    for (a in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) w.dispatchKeyEvent(KeyEvent(now, now, a, code, 0, meta))
}

@Composable
fun Cursor(b: Browser) = Text("↖", Modifier.offset { IntOffset(b.cx.toInt(), b.cy.toInt()) }, color = Color.Magenta, fontSize = 26.sp)

@Composable
fun FocusExit(b: Browser, modifier: Modifier) {
    val act = LocalContext.current as ComponentActivity
    DisposableEffect(Unit) {
        val bars = WindowCompat.getInsetsController(act.window, act.window.decorView)
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
    SmallFloatingActionButton({ b.focusMode = false }, modifier.padding(8.dp)) { Text("✕") }
}

@Composable
fun PowerBars(b: Browser) {
    val t = b.tab
    if (t.home) return
    if (b.zoomBar) {
        var z by remember(t.url) { mutableFloatStateOf(zooms(t.web).getInt(site(t.web), 100).toFloat()) }
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${z.toInt()}%")
            Slider(z, { z = it; zooms(t.web).edit().putInt(site(t.web), it.toInt()).apply(); applyZoom(t.web) },
                Modifier.weight(1f).padding(horizontal = 8.dp), valueRange = 50f..200f)
            Btn("✕") { b.zoomBar = false }
        }
    }
    if (b.keys) {
        var ctrl by remember { mutableStateOf(false) }
        var alt by remember { mutableStateOf(false) }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Btn(if (ctrl) "● Ctrl" else "Ctrl") { ctrl = !ctrl }
            Btn(if (alt) "● Alt" else "Alt") { alt = !alt }
            val list = listOf("Esc" to KeyEvent.KEYCODE_ESCAPE, "Tab" to KeyEvent.KEYCODE_TAB, "←" to KeyEvent.KEYCODE_DPAD_LEFT,
                "↑" to KeyEvent.KEYCODE_DPAD_UP, "↓" to KeyEvent.KEYCODE_DPAD_DOWN, "→" to KeyEvent.KEYCODE_DPAD_RIGHT) +
                "SPFZACXV".map { it.toString() to KeyEvent.keyCodeFromString("KEYCODE_$it") }
            list.forEach { (label, code) ->
                Btn(label) {
                    var meta = 0
                    if (ctrl) meta = meta or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
                    if (alt) meta = meta or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
                    key(t.web, code, meta); ctrl = false; alt = false
                }
            }
        }
    }
    if (b.mouse) {
        Row(Modifier.fillMaxWidth().height(150.dp).padding(horizontal = 8.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().background(Panel)
                .pointerInput(Unit) { detectTapGestures(onTap = { b.click(MotionEvent.BUTTON_PRIMARY) }, onLongPress = { b.click(MotionEvent.BUTTON_SECONDARY) }) }
                .pointerInput(Unit) {
                    detectDragGestures { _, d ->
                        val w = b.tab.web
                        b.cx = (b.cx + d.x * 1.4f).coerceIn(0f, maxOf(0f, w.width - 1f))
                        b.cy = (b.cy + d.y * 1.4f).coerceIn(0f, maxOf(0f, w.height - 1f))
                        mouse(w, MotionEvent.ACTION_HOVER_MOVE, b.cx, b.cy)
                    }
                }, Alignment.Center) { Text("Touchpad", color = Muted) }
            Box(Modifier.width(48.dp).fillMaxHeight().background(Panel2).pointerInput(Unit) {
                detectVerticalDragGestures { _, dy -> mouse(b.tab.web, MotionEvent.ACTION_SCROLL, b.cx, b.cy, scroll = dy / 40f) }
            }, Alignment.Center) { Text("⇕") }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
            Btn("Left click") { b.click(MotionEvent.BUTTON_PRIMARY) }
            Btn("Right click") { b.click(MotionEvent.BUTTON_SECONDARY) }
        }
    }
}

fun Browser.toggleSplit() {
    if (split != null) { split = null; return }
    val top = tab
    var other = tabs.firstOrNull { it !== top && !it.home && it.incognito == top.incognito }
    if (other == null) {
        newTab(top.incognito)
        if (tab === top) return
        other = tab; open("https://www.google.com"); select(tabs.indexOf(top))
    }
    split = other
    other.web.onResume()
}

@Composable
fun ColumnScope.SplitPane(b: Browser) {
    val other = b.split ?: return
    if (other === b.tab) return
    // Swap decides which pane the address bar and tools control
    Btn("⇅ Swap panes") { val old = b.tab; b.select(b.tabs.indexOf(other)); b.split = old; old.web.onResume() }
    AndroidView({ FrameLayout(it) }, Modifier.weight(1f).fillMaxWidth()) { frame ->
        if (frame.getChildAt(0) !== other.web) {
            frame.removeAllViews()
            (other.web.parent as? ViewGroup)?.removeView(other.web)
            frame.addView(other.web, FrameLayout.LayoutParams(-1, -1))
        }
    }
}
