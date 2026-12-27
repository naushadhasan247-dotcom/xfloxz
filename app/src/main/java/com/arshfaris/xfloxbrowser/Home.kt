@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.arshfaris.xfloxbrowser

import android.net.TrafficStats
import android.net.Uri
import android.os.Process
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.lerp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

fun Modifier.glass(on: Boolean = false): Modifier {
    val shape = RoundedCornerShape(22.dp)
    return clip(shape)
        .background(Brush.linearGradient(listOf(Fg.copy(if (on) .18f else .07f), Fg.copy(.02f))))
        .border(1.dp, Brush.linearGradient(listOf(Cyan.copy(.8f), Gold.copy(if (on) 1f else .3f))), shape)
}

@Composable
fun Home(b: Browser) {
    val t = b.tab
    var ask by remember { mutableStateOf("") }
    var speed by remember { mutableStateOf("0 KB/s") }
    LaunchedEffect(Unit) {
        var last = TrafficStats.getUidRxBytes(Process.myUid())
        while (true) {
            delay(1000)
            val now = TrafficStats.getUidRxBytes(Process.myUid())
            val d = (now - last).coerceAtLeast(0); last = now
            speed = if (d >= 1048576) "%.1f MB/s".format(d / 1048576.0) else "${d / 1024} KB/s"
        }
    }
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val dial = listOf("Xflox App" to b.xflox, "AI Studio" to "https://aistudio.google.com", "GitHub" to "https://github.com",
        "Google" to "https://www.google.com", "YouTube" to "https://m.youtube.com") +
        (b.shortcuts + b.bookmarks).distinct().map { (Uri.parse(it).host ?: it) to it } + ("Add Shortcut" to "+")
    LazyVerticalGrid(
        GridCells.Fixed(if (Theme.layout == "icons" || Theme.layout == "minimal") 4 else 3),
        Modifier.fillMaxSize().background(Brush.linearGradient(listOf(lerp(Ink, Cyan, .10f), Ink, lerp(Ink, Gold, .10f)))),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(span = full) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val hour = java.time.LocalTime.now().hour
                Text(when (hour) { in 5..11 -> "सुप्रभात ☀"; in 12..16 -> "नमस्ते 👋"; in 17..20 -> "शुभ संध्या 🌆"; else -> "देर रात की browsing 🌙" },
                    fontSize = 13.sp, color = Muted)
                Text("Xflox Fast Browser", fontSize = 27.sp, fontWeight = FontWeight.Black,
                    style = LocalTextStyle.current.copy(brush = Brush.horizontalGradient(listOf(Cyan, Gold))))
                Text(if (b.adBlock) "TURBO • AD-BLOCK ON" else "AD-BLOCK OFF", Modifier.padding(top = 8.dp)
                    .glass(b.adBlock).clickable { b.toggle("ad") }.padding(14.dp, 6.dp), fontSize = 12.sp)
                Row {
                    Chip("🎨 Theme") { Theme.picker = true }
                    Chip("🔐 Private") { Private.enter(b) }
                    Chip("✦ AI चैट", true) { Ai.open = true }
                }
            }
        }
        if (Theme.layout != "minimal") item(span = full) {
            Row(Modifier.fillMaxWidth().glass().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat("≈ %.1f MB".format(b.blockedCount * 0.05), "Data saved")
                Stat("${b.blockedCount}", "Ads blocked")
                Stat(speed, "Download")
            }
        }
        if (Theme.layout != "minimal") item(span = full) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("PC Desktop", t.desktop) { b.toggleDesktop() }
                    Pill("Lite / No-Image", b.noImages) { b.toggle("img") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Incognito Tab", t.incognito) { if (t.incognito) b.close(t) else b.newTab(true) }
                    Pill("Force Dark Web", b.dark) { b.toggle("dark") }
                }
            }
        }
        val last = if (t.incognito) null else t.url.ifEmpty { b.history.firstOrNull() }
        if (last != null) item(span = full) {
            Column(Modifier.fillMaxWidth().glass(true).clickable { b.resume(last) }.padding(16.dp)) {
                Text("Quick Resume", color = Gold, fontWeight = FontWeight.Bold)
                Text(last, maxLines = 1, fontSize = 12.sp)
            }
        }
        items(dial, span = { GridItemSpan(if (Theme.layout == "list") maxLineSpan else 1) }) { (name, url) ->
            val press = Modifier.combinedClickable(
                onLongClick = { if (url in b.shortcuts) b.removeShortcut(url) else if (name == "Xflox App") ask = "xflox" },
                onClick = { when { url == "+" -> ask = "add"; url.isEmpty() -> ask = "xflox"; else -> b.open(url) } })
            val letter = if (url == "+") "+" else name.removePrefix("www.").take(1).uppercase()
            when (Theme.layout) {
                "list" -> Row(Modifier.fillMaxWidth().glass().then(press).padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(letter, Modifier.width(36.dp), fontSize = 22.sp, color = Cyan)
                    Text(name, maxLines = 1)
                }
                "icons", "minimal" -> Column(Modifier.then(press), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(58.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Cyan.copy(.28f), Gold.copy(.28f)))), Alignment.Center) {
                        Text(letter, fontSize = 22.sp, color = Fg, fontWeight = FontWeight.Bold)
                    }
                    Text(name, fontSize = 11.sp, maxLines = 1)
                }
                else -> Column(Modifier.height(88.dp).glass().then(press), Arrangement.Center, Alignment.CenterHorizontally) {
                    Text(letter, fontSize = 26.sp, color = Cyan)
                    Text(name, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }
    if (ask.isNotEmpty()) {
        var input by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { ask = "" },
            title = { Text(if (ask == "add") "Add shortcut" else "Xflox App web address") },
            text = { OutlinedTextField(input, { input = it }, singleLine = true, placeholder = { Text("example.com") }) },
            confirmButton = { TextButton({ if (ask == "add") b.addShortcut(input) else b.saveXflox(input); ask = "" }) { Text("Save") } })
    }
}

@Composable
private fun Stat(value: String, label: String) = Column {
    Text(value, fontSize = 18.sp, color = Cyan, fontWeight = FontWeight.Bold)
    Text(label, fontSize = 11.sp)
}

@Composable
private fun RowScope.Pill(label: String, on: Boolean, action: () -> Unit) =
    Text((if (on) "● " else "○ ") + label, Modifier.weight(1f).glass(on).clickable { action() }.padding(12.dp), fontSize = 13.sp)
