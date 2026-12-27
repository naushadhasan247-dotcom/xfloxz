package com.arshfaris.xfloxbrowser

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Neon: Brush get() = Brush.linearGradient(listOf(Cyan, Gold))

// A soft halo made of a few wide, faint strokes behind a rounded shape
fun Modifier.neonGlow(radius: Float = 100f): Modifier = drawBehind {
    val r = minOf(radius.dp.toPx(), size.height / 2)
    for (i in 4 downTo 1) {
        val s = i * 2.5.dp.toPx()
        drawRoundRect(Neon, Offset(-s / 2, -s / 2), Size(size.width + s, size.height + s), CornerRadius(r + s / 2), alpha = .05f, style = Stroke(s))
    }
}

// Line icons drawn on a 24 x 24 grid
@Composable
fun LineIcon(name: String, modifier: Modifier = Modifier, color: Color? = null) {
    val a = Cyan
    val c = Gold
    Canvas(modifier) {
        val u = size.minDimension / 24f
        val brush = if (color != null) Brush.linearGradient(listOf(color, color)) else Brush.linearGradient(listOf(a, c))
        drawIcon(name, u, brush)
    }
}

private fun DrawScope.drawIcon(name: String, u: Float, b: Brush) {
    val line = Stroke(1.7f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun path(build: Path.() -> Unit) = drawPath(Path().apply(build), b, style = line)
    fun seg(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(b, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), 1.7f * u, StrokeCap.Round)
    fun ring(x: Float, y: Float, r: Float) = drawCircle(b, r * u, Offset(x * u, y * u), style = line)
    fun box(x: Float, y: Float, w: Float, h: Float, r: Float) = drawRoundRect(b, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u), style = line)
    fun Path.m(x: Float, y: Float) = moveTo(x * u, y * u)
    fun Path.l(x: Float, y: Float) = lineTo(x * u, y * u)
    fun star(x: Float, y: Float, r: Float) = path {
        m(x, y - r); quadraticTo(x * u, y * u, (x + r) * u, y * u); quadraticTo(x * u, y * u, x * u, (y + r) * u)
        quadraticTo(x * u, y * u, (x - r) * u, y * u); quadraticTo(x * u, y * u, x * u, (y - r) * u)
    }
    when (name) {
        "home" -> { path { m(3f, 11f); l(12f, 3.5f); l(21f, 11f); l(19f, 11f); l(19f, 20f); l(5f, 20f); l(5f, 11f); close() }; box(9.5f, 13.5f, 5f, 6.5f, 1f) }
        "back" -> path { m(15f, 5f); l(8f, 12f); l(15f, 19f) }
        "plus" -> { seg(12f, 5f, 12f, 19f); seg(5f, 12f, 19f, 12f) }
        "tabs" -> { box(4f, 7f, 13f, 13f, 3f); path { m(8f, 4f); l(18f, 4f); quadraticTo(20f * u, 4f * u, 20f * u, 6f * u); l(20f, 16f) } }
        "dots" -> listOf(5f, 12f, 19f).forEach { drawCircle(b, 1.7f * u, Offset(it * u, 12f * u)) }
        "search" -> { ring(10.5f, 10.5f, 6.5f); seg(15.5f, 15.5f, 20f, 20f) }
        "mic" -> { box(9f, 3f, 6f, 11f, 3f); path { m(6f, 11f); cubicTo(6f * u, 19f * u, 18f * u, 19f * u, 18f * u, 11f * u) }; seg(12f, 17f, 12f, 21f) }
        "scan" -> {
            path { m(3f, 8f); l(3f, 3f); l(8f, 3f) }; path { m(16f, 3f); l(21f, 3f); l(21f, 8f) }
            path { m(21f, 16f); l(21f, 21f); l(16f, 21f) }; path { m(8f, 21f); l(3f, 21f); l(3f, 16f) }
            box(7.5f, 7.5f, 3.5f, 3.5f, .5f); box(13f, 7.5f, 3.5f, 3.5f, .5f); box(7.5f, 13f, 3.5f, 3.5f, .5f); seg(13.5f, 14.5f, 16.5f, 14.5f)
        }
        "spark" -> { star(10f, 13f, 8f); star(18.5f, 5.5f, 3.5f); star(5f, 5f, 2f) }
        "games" -> {
            path { m(7f, 7f); l(17f, 7f); cubicTo(22f * u, 7f * u, 23f * u, 19f * u, 19f * u, 18f * u); l(15f, 15f); l(9f, 15f); l(5f, 18f)
                cubicTo(1f * u, 19f * u, 2f * u, 7f * u, 7f * u, 7f * u) }
            seg(7.5f, 9.5f, 7.5f, 12.5f); seg(6f, 11f, 9f, 11f); ring(15.5f, 10f, .6f); ring(17.5f, 12f, .6f)
        }
        "download" -> { seg(12f, 3f, 12f, 14f); path { m(7f, 10f); l(12f, 15f); l(17f, 10f) }; path { m(4f, 16f); l(4f, 20f); l(20f, 20f); l(20f, 16f) } }
        "shield", "vpn" -> {
            path { m(12f, 2.5f); l(20f, 5.5f); l(20f, 11f); cubicTo(20f * u, 16f * u, 16.5f * u, 19.5f * u, 12f * u, 21.5f * u)
                cubicTo(7.5f * u, 19.5f * u, 4f * u, 16f * u, 4f * u, 11f * u); l(4f, 5.5f); close() }
            if (name == "vpn") { ring(9.5f, 12f, 2.3f); seg(11.8f, 12f, 16.5f, 12f); seg(15f, 12f, 15f, 14.5f) }
        }
        "news" -> {
            path { m(4f, 4f); l(17f, 4f); l(17f, 18f); quadraticTo(17f * u, 20f * u, 19f * u, 20f * u); l(6f, 20f); quadraticTo(4f * u, 20f * u, 4f * u, 18f * u); close() }
            path { m(17f, 8f); l(21f, 8f); l(21f, 18f); quadraticTo(21f * u, 20f * u, 19f * u, 20f * u) }
            box(7f, 7f, 4f, 4f, .5f); seg(13f, 8f, 14.5f, 8f); seg(13f, 11f, 14.5f, 11f); seg(7f, 14f, 14f, 14f); seg(7f, 17f, 14f, 17f)
        }
        "person" -> { ring(12f, 12f, 10f); ring(12f, 9.5f, 3.3f); path { m(6f, 19f); cubicTo(8f * u, 14f * u, 16f * u, 14f * u, 18f * u, 19f * u) } }
        "chip" -> {
            box(6f, 6f, 12f, 12f, 2f); box(9.5f, 9.5f, 5f, 5f, 1f)
            listOf(9f, 12f, 15f).forEach { seg(it, 2.5f, it, 6f); seg(it, 18f, it, 21.5f); seg(2.5f, it, 6f, it); seg(18f, it, 21.5f, it) }
        }
        "rain" -> {
            path { m(7f, 14f); cubicTo(2f * u, 14f * u, 3f * u, 7.5f * u, 8f * u, 8.5f * u); cubicTo(9f * u, 3f * u, 17f * u, 3f * u, 17f * u, 9f * u)
                cubicTo(22f * u, 9f * u, 22f * u, 14f * u, 17f * u, 14f * u) }
            seg(8f, 17f, 7f, 20f); seg(12.5f, 16f, 11f, 19f); seg(11f, 19f, 13f, 19f); seg(13f, 19f, 11.5f, 22f); seg(17f, 17f, 16f, 20f)
        }
        "cloud" -> path { m(7f, 18f); cubicTo(1f * u, 18f * u, 2f * u, 9.5f * u, 8f * u, 11f * u); cubicTo(9f * u, 4f * u, 18f * u, 4f * u, 17.5f * u, 11.5f * u)
            cubicTo(23f * u, 11f * u, 23f * u, 18f * u, 17f * u, 18f * u); close() }
        "sun" -> { ring(12f, 12f, 4.5f); for (i in 0..7) { val t = i * Math.PI / 4; seg(12f + 7f * Math.cos(t).toFloat(), 12f + 7f * Math.sin(t).toFloat(), 12f + 9.5f * Math.cos(t).toFloat(), 12f + 9.5f * Math.sin(t).toFloat()) } }
    }
}

@Composable
private fun NavItem(icon: String, on: Boolean, modifier: Modifier, badge: String = "", action: () -> Unit) =
    Box(modifier.height(56.dp).clickable { action() }, Alignment.Center) {
        LineIcon(icon, Modifier.size(25.dp), if (on) Cyan else Muted)
        if (badge.isNotEmpty()) Text(badge, Modifier.padding(top = 3.dp, end = 3.dp), fontSize = 10.sp, color = Muted)
    }

// The curved bar with the raised + button. Swipe sideways to change tab, swipe up to refresh.
@Composable
fun BottomBar(b: Browser, menu: () -> Unit, tabs: () -> Unit) {
    val t = b.tab
    val fill = Panel
    val edge = Neon
    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 6.dp).height(82.dp)
        .pointerInput(Unit) {
            var dx = 0f
            detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
                if (kotlin.math.abs(dx) > 120 && b.tabs.size > 1) b.select((b.index + if (dx < 0) 1 else b.tabs.size - 1) % b.tabs.size)
            }) { _, d -> dx += d }
        }
        .pointerInput(Unit) {
            var dy = 0f
            detectVerticalDragGestures(onDragStart = { dy = 0f }, onDragEnd = {
                if (dy < -40.dp.toPx() && !b.tab.home) { b.tab.web.reload(); b.toast("⟳ रिफ्रेश") }
            }) { _, d -> dy += d }
        }) {
        Canvas(Modifier.matchParentSize()) {
            val top = 22.dp.toPx()
            val r = 28.dp.toPx()
            val cx = size.width / 2
            val half = 54.dp.toPx()
            val low = 62.dp.toPx()
            fun Path.upper() {
                lineTo(cx - half, top)
                cubicTo(cx - half * .5f, top, cx - half * .66f, low, cx, low)
                cubicTo(cx + half * .66f, low, cx + half * .5f, top, cx + half, top)
                lineTo(size.width - r, top)
            }
            val shape = Path().apply {
                moveTo(0f, top + r); quadraticTo(0f, top, r, top); upper()
                quadraticTo(size.width, top, size.width, top + r)
                lineTo(size.width, size.height - r); quadraticTo(size.width, size.height, size.width - r, size.height)
                lineTo(r, size.height); quadraticTo(0f, size.height, 0f, size.height - r); close()
            }
            drawPath(shape, fill)
            val rim = Path().apply { moveTo(r, top); upper() }
            drawPath(rim, edge, alpha = .18f, style = Stroke(7.dp.toPx()))
            drawPath(rim, edge, style = Stroke(1.4.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            NavItem("home", t.home, Modifier.weight(1f)) { t.home = true }
            NavItem("back", false, Modifier.weight(1f)) { if (!t.home && t.web.canGoBack()) t.web.goBack() else t.home = true }
            Spacer(Modifier.weight(1.2f))
            NavItem("tabs", false, Modifier.weight(1f), "${b.tabs.size}") { tabs() }
            NavItem("dots", false, Modifier.weight(1f)) { menu() }
        }
        Box(Modifier.align(Alignment.TopCenter).size(54.dp).neonGlow().clip(CircleShape)
            .drawBehind { drawCircle(fill); drawCircle(edge, alpha = .22f); drawCircle(edge, style = Stroke(1.6.dp.toPx())) }
            .clickable { b.newTab() }, Alignment.Center) { LineIcon("plus", Modifier.size(28.dp), Fg) }
    }
}
