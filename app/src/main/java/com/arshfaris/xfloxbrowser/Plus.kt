@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.arshfaris.xfloxbrowser

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.io.File
import java.time.LocalDate

private const val WIFI_LIMIT = 20_000_000L
val TILES = listOf("youtube" to "YouTube", "google" to "Google", "instagram" to "Instagram", "aistudio" to "AI Studio",
    "games" to "Games", "downloads" to "Downloads", "vpn" to "VPN", "news" to "News")

// Text picked in any app, handed to the AI chat
class SelectTextActivity : Activity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        Plus.selected = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.take(8000)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}

object Plus {
    var selected by mutableStateOf<String?>(null)
    var splashDone by mutableStateOf(false)
    var limitMb by mutableIntStateOf(0)
    var wifiOnly by mutableStateOf(false)
    var wallpaper by mutableStateOf<ImageBitmap?>(null)
    var tiles by mutableStateOf(TILES.map { it.first })
    var studyUntil by mutableLongStateOf(0L)
    var blockList by mutableStateOf("youtube.com\ninstagram.com\nfacebook.com")

    fun prefs(c: Context) = c.getSharedPreferences("plus", 0)
    private fun wallFile(c: Context) = File(c.filesDir, "wallpaper")

    fun load(c: Context) {
        val p = prefs(c)
        limitMb = p.getInt("limit", 0)
        wifiOnly = p.getBoolean("wifi", false)
        tiles = p.getString("tiles", null)?.split(',')?.filter { id -> TILES.any { it.first == id } } ?: TILES.map { it.first }
        studyUntil = p.getLong("study", 0)
        blockList = p.getString("block", blockList)!!
        loadWall(c)
    }

    private fun loadWall(c: Context) {
        val f = wallFile(c)
        wallpaper = if (!f.exists()) null else runCatching {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, size)
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = maxOf(1, maxOf(size.outWidth, size.outHeight) / 1800) })?.asImageBitmap()
        }.getOrNull()
    }

    fun setWall(c: Context, uri: Uri?) {
        if (uri == null) wallFile(c).delete()
        else runCatching { c.contentResolver.openInputStream(uri)!!.use { i -> wallFile(c).outputStream().use { i.copyTo(it) } } }
        loadWall(c)
    }

    fun saveTiles(c: Context, list: List<String>) { tiles = list; prefs(c).edit().putString("tiles", list.joinToString(",")).apply() }

    // Warns once a day at 80% and once at 100% of the daily limit
    fun checkLimit(a: Activity) {
        if (limitMb <= 0 || a.isFinishing) return
        val used = Usage.today(a)
        val max = limitMb * 1048576L
        val level = if (used >= max) 100 else if (used >= max * 8 / 10) 80 else return
        val key = "warned-${LocalDate.now()}-$limitMb"
        if (prefs(a).getInt(key, 0) >= level) return
        prefs(a).edit().putInt(key, level).apply()
        AlertDialog.Builder(a).setTitle("डेटा लिमिट $level%")
            .setMessage("आज ${dataSize(used)} खर्च हुआ। आपकी लिमिट $limitMb MB है।").setPositiveButton("ठीक है", null).show()
    }

    fun holdForWifi(c: Context, bytes: Long) =
        wifiOnly && bytes > WIFI_LIMIT && c.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    val studying get() = System.currentTimeMillis() < studyUntil

    fun blocked(url: String): Boolean {
        if (!studying) return false
        val host = Uri.parse(url).host ?: return false
        return blockList.lines().map { it.trim().lowercase() }.filter { it.isNotEmpty() }.any { host == it || host.endsWith(".$it") }
    }

    const val BLOCK_PAGE = "<meta name=viewport content='width=device-width'><body style='background:#070b11;color:#38d9f5;font:22px sans-serif;text-align:center;padding-top:35%'>📚 Study mode चालू है<br><br><span style='color:#aaa;font-size:15px'>पढ़ाई पूरी करके वापस आइए</span></body>"

    fun stopIfBlocked(v: WebView, url: String) {
        if (blocked(url)) v.post { v.stopLoading(); v.loadDataWithBaseURL(null, BLOCK_PAGE, "text/html", "utf-8", null) }
    }

    fun study(b: Browser, minutes: Int) {
        studyUntil = if (minutes == 0) 0 else System.currentTimeMillis() + minutes * 60_000L
        prefs(b.act).edit().putLong("study", studyUntil).apply()
        b.tabs.forEach { if (it.url.startsWith("http") && !it.home) it.web.loadUrl(it.url) }
    }

    // Spoken commands. Returns false when the words should be searched instead.
    fun command(b: Browser, said: String, sheet: (String) -> Unit): Boolean {
        val s = said.lowercase().trim()
        fun has(vararg w: String) = w.any { it in s }
        val verb = has("खोलो", "खोल दो", "kholo", "open ", "लगाओ", "lagao", "चालू करो", "chalu karo")
        val site = when {
            has("youtube", "यूट्यूब") -> "https://m.youtube.com"
            has("instagram", "इंस्टाग्राम") -> "https://www.instagram.com"
            has("ai studio", "एआई स्टूडियो") -> "https://aistudio.google.com"
            has("google", "गूगल") -> "https://www.google.com"
            has("news", "न्यूज़", "खबर") -> "https://news.google.com/?hl=hi&gl=IN&ceid=IN:hi"
            else -> null
        }
        val short = s.split(' ').size <= 5
        if (!short) return false
        when {
            site != null && verb -> b.open(site)
            has("dark mode", "डार्क मोड") -> { Theme.mode = "dark"; Theme.save(b.act) }
            has("light mode", "लाइट मोड") -> { Theme.mode = "light"; Theme.save(b.act) }
            has("new tab", "नया टैब", "naya tab") -> b.newTab()
            has("private tab", "incognito", "प्राइवेट टैब") -> b.newTab(true)
            verb && has("download", "डाउनलोड") -> sheet("dl")
            s in listOf("refresh", "reload", "रिफ्रेश", "रिफ्रेश करो") -> if (!b.tab.home) b.tab.web.reload()
            s in listOf("back", "go back", "पीछे", "पीछे जाओ") -> if (b.tab.web.canGoBack()) b.tab.web.goBack() else b.tab.home = true
            else -> return false
        }
        return true
    }
}

@Composable
fun Splash() {
    if (Plus.splashDone) return
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(650)); delay(350); Plus.splashDone = true }
    Box(Modifier.fillMaxSize().background(Ink), Alignment.Center) {
        Text("✦ XFLOX", Modifier.scale(.6f + .4f * grow.value).alpha(grow.value), fontSize = 46.sp, fontWeight = FontWeight.Black,
            style = LocalTextStyle.current.copy(brush = Neon))
    }
}

@Composable
fun StudySheet(b: Browser) {
    var left by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { left = (Plus.studyUntil - System.currentTimeMillis()).coerceAtLeast(0) / 1000; delay(1000) } }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp)) {
        Text("📚 Study mode", fontSize = 22.sp, color = Cyan)
        if (left > 0) {
            Text("%02d:%02d बाकी".format(left / 60, left % 60), fontSize = 40.sp, color = Gold)
            Chip("बंद करें") { Plus.study(b, 0); left = 0 }
        } else Row { listOf(25, 45, 60, 120).forEach { m -> Chip("$m मिनट", true) { Plus.study(b, m) } } }
        OutlinedTextField(Plus.blockList, { Plus.blockList = it; Plus.prefs(b.act).edit().putString("block", it).apply() },
            Modifier.fillMaxWidth().padding(top = 12.dp), label = { Text("बंद रहने वाली sites (हर line में एक)") },
            minLines = 3, enabled = left == 0L)
    }
}

@Composable
fun IconSheet(b: Browser) {
    val c = LocalContext.current
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 24.dp)) {
        Text("🧩 Home icons", fontSize = 22.sp, color = Cyan)
        val shown = Plus.tiles
        val all = shown + TILES.map { it.first }.filter { it !in shown }
        all.forEach { id ->
            val i = shown.indexOf(id)
            fun move(to: Int) = Plus.saveTiles(c, shown.toMutableList().apply { add(to, removeAt(i)) })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(TILES.first { it.first == id }.second, Modifier.weight(1f))
                if (i > 0) Btn("▲") { move(i - 1) }
                if (i >= 0 && i < shown.lastIndex) Btn("▼") { move(i + 1) }
                Switch(i >= 0, { on -> Plus.saveTiles(c, if (on) shown + id else shown - id) })
            }
        }
        Text("नया icon: कोई site खोलें → ⋮ → Add shortcut", fontSize = 12.sp, color = Muted)
        b.shortcuts.forEach { url ->
            Row(verticalAlignment = Alignment.CenterVertically) { Text(url, Modifier.weight(1f), maxLines = 1); Btn("✕") { b.removeShortcut(url) } }
        }
    }
}

@Composable
fun WallpaperSheet() {
    val c = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) Plus.setWall(c, u) }
    Column(Modifier.padding(18.dp).padding(bottom = 24.dp)) {
        Text("🖼 Home wallpaper", fontSize = 22.sp, color = Cyan)
        Text("Xflox home layout पर दिखेगा।", fontSize = 12.sp, color = Muted)
        Row { Chip("फ़ोटो चुनें", true) { pick.launch(arrayOf("image/*")) }; if (Plus.wallpaper != null) Chip("हटाएँ") { Plus.setWall(c, null) } }
    }
}
