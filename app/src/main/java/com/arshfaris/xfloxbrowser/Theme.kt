package com.arshfaris.xfloxbrowser

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

class Palette(val name: String, val dark1: Long, val dark2: Long, val light1: Long, val light2: Long)

val PALETTES = listOf(
    Palette("Xflox", 0xFF38D9F5, 0xFF9B7CFF, 0xFF006D80, 0xFF5A3FC0),
    Palette("Neon", 0xFF35E6FF, 0xFFFFC247, 0xFF00677A, 0xFF8A5A00),
    Palette("Royal", 0xFFB79CFF, 0xFFFF8FD1, 0xFF5B35B5, 0xFFA1266E),
    Palette("Emerald", 0xFF4CE5A1, 0xFFD6F26A, 0xFF006C45, 0xFF566500),
    Palette("Rose", 0xFFFF7A95, 0xFFFFB38A, 0xFFAF1F45, 0xFF94450F),
    Palette("Ocean", 0xFF6FB6FF, 0xFF66F0DA, 0xFF0A57A8, 0xFF006B5E),
    Palette("Gold", 0xFFFFD15C, 0xFFFFF0B8, 0xFF795900, 0xFF6B5D2E))

val MODES = listOf("system" to "📱 System", "light" to "☀ Light", "dark" to "🌙 Dark", "amoled" to "⬛ AMOLED")
val LAYOUTS = listOf("neo" to "✦ Xflox", "grid" to "▦ Grid", "icons" to "◉ Icons", "list" to "☰ List", "minimal" to "○ Minimal")

object Theme {
    var mode by mutableStateOf("dark")
    var palette by mutableIntStateOf(0)
    var layout by mutableStateOf("neo")
    var topBar by mutableStateOf(false)
    var systemDark by mutableStateOf(true)
    var picker by mutableStateOf(false)
    val dark get() = when (mode) { "light" -> false; "system" -> systemDark; else -> true }

    fun load(c: Context) {
        val p = c.getSharedPreferences("theme", 0)
        mode = p.getString("mode", "dark")!!
        palette = p.getInt("palette", 0).coerceIn(0, PALETTES.lastIndex)
        layout = p.getString("layout2", "neo")!!
        topBar = p.getBoolean("top", false)
        systemDark = c.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    fun save(c: Context) = c.getSharedPreferences("theme", 0).edit()
        .putString("mode", mode).putInt("palette", palette).putString("layout2", layout).putBoolean("top", topBar).apply()
}

// Every screen reads these, so a theme change repaints the whole app
val Cyan: Color get() = PALETTES[Theme.palette].let { Color(if (Theme.dark) it.dark1 else it.light1) }
val Gold: Color get() = PALETTES[Theme.palette].let { Color(if (Theme.dark) it.dark2 else it.light2) }
val Ink: Color get() = if (!Theme.dark) Color(0xFFF7F7FC) else if (Theme.mode == "amoled") Color.Black else Color(0xFF070B11)
val Panel: Color get() = if (!Theme.dark) Color(0xFFFFFFFF) else if (Theme.mode == "amoled") Color(0xFF0E0E12) else Color(0xFF131A26)
val Panel2: Color get() = if (!Theme.dark) Color(0xFFE9E9F4) else if (Theme.mode == "amoled") Color(0xFF1A1A21) else Color(0xFF1C2535)
val Fg: Color get() = if (Theme.dark) Color(0xFFF1F0FA) else Color(0xFF17152A)
val Muted: Color get() = if (Theme.dark) Color(0xFF9D9BB5) else Color(0xFF5F5D73)

@Composable
fun XfloxTheme(forceDarkWeb: Boolean, content: @Composable () -> Unit) {
    val act = LocalContext.current as ComponentActivity
    val system = isSystemInDarkTheme()
    SideEffect { Theme.systemDark = system }
    val dark = Theme.dark
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val colors = base.copy(primary = Cyan, onPrimary = if (dark) Color.Black else Color.White, secondary = Gold,
        background = Ink, onBackground = Fg, surface = Ink, onSurface = Fg, onSurfaceVariant = Muted,
        surfaceVariant = Panel2, surfaceContainerLowest = Ink, surfaceContainerLow = Panel, surfaceContainer = Panel,
        surfaceContainerHigh = Panel2, surfaceContainerHighest = Panel2,
        secondaryContainer = Panel2, onSecondaryContainer = Fg, primaryContainer = Panel2, onPrimaryContainer = Cyan)
    val bar = Ink.toArgb()
    SideEffect {
        // WebView only darkens websites under a dark window theme, so "Dark websites" keeps it dark
        act.setTheme(if (dark || forceDarkWeb) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        @Suppress("DEPRECATION")
        act.window.statusBarColor = bar
        @Suppress("DEPRECATION")
        act.window.navigationBarColor = bar
        WindowCompat.getInsetsController(act.window, act.window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colors, content = content)
}

@Composable
fun ThemeSheet() {
    val c = LocalContext.current
    fun set(change: () -> Unit) { change(); Theme.save(c) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
        Text("🎨 Appearance", fontSize = 22.sp, color = Cyan)
        @Composable
        fun heading(s: String) = Text(s, Modifier.padding(top = 14.dp, bottom = 6.dp), color = Gold)
        heading("Mode")
        Row { MODES.take(2).forEach { (k, n) -> Chip(n, Theme.mode == k) { set { Theme.mode = k } } } }
        Row { MODES.drop(2).forEach { (k, n) -> Chip(n, Theme.mode == k) { set { Theme.mode = k } } } }
        heading("Color theme")
        PALETTES.indices.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { i ->
                    val p = PALETTES[i]
                    Column(Modifier.weight(1f).clickable { set { Theme.palette = i } }.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(48.dp).clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(p.dark1), Color(p.dark2))))
                            .border(if (Theme.palette == i) 4.dp else 0.dp, if (Theme.palette == i) Fg else Color.Transparent, CircleShape))
                        Text(p.name, fontSize = 12.sp)
                    }
                }
            }
        }
        heading("Home layout")
        LAYOUTS.chunked(3).forEach { row -> Row { row.forEach { (k, n) -> Chip(n, Theme.layout == k) { set { Theme.layout = k } } } } }
        heading("Address bar")
        Row {
            Chip("⬇ नीचे", !Theme.topBar) { set { Theme.topBar = false } }
            Chip("⬆ ऊपर", Theme.topBar) { set { Theme.topBar = true } }
        }
    }
}
