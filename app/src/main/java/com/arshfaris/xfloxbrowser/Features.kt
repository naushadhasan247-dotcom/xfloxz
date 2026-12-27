package com.arshfaris.xfloxbrowser

import android.app.*
import android.content.*
import android.graphics.*
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.view.View
import android.webkit.*
import android.widget.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

val GROUPS = listOf("Work", "Study", "Fun")

fun secure(u: String): String {
    val h = Uri.parse(u).host ?: return u
    val local = h == "localhost" || h.matches(Regex("[0-9.]+"))
    return if (u.startsWith("http://", true) && !local) "https://" + u.substring(7) else u
}

fun Browser.privacy(key: String) {
    if (key == "https") httpsOnly = !httpsOnly else block3p = !block3p
    prefs.edit().putBoolean("https", httpsOnly).putBoolean("c3p", block3p).apply()
    tabs.forEach {
        val cm = if (it.incognito) androidx.webkit.WebViewCompat.getProfile(it.web).cookieManager else CookieManager.getInstance()
        cm.setAcceptThirdPartyCookies(it.web, !block3p)
    }
}

fun Browser.reopen() {
    val u = (if (closed.isEmpty()) return toast("No closed tab") else closed.removeAt(closed.lastIndex))
    newTab(); open(u)
}

fun Browser.longPress(c: Context, web: WebView): Boolean {
    val hit = web.hitTestResult
    val type = hit.type
    val link = WebView.HitTestResult.SRC_ANCHOR_TYPE
    val image = WebView.HitTestResult.IMAGE_TYPE
    val both = WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
    if (type != link && type != image && type != both) return false
    val extra = hit.extra ?: return false
    val incognito = tab.incognito
    fun menu(href: String?, img: String?) {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        if (href != null && href.startsWith("http")) {
            items.add("Open in new tab" to { newTab(incognito); open(href) })
            items.add("Open in incognito" to { newTab(true); if (tab.incognito) open(href) })
            items.add("Copy link" to { c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("link", href)) })
        }
        if (img != null && img.startsWith("http")) items.add("Download image" to {
            val cm = if (incognito) androidx.webkit.WebViewCompat.getProfile(web).cookieManager else CookieManager.getInstance()
            downloads.start(URLUtil.guessFileName(img, null, null), img, web.settings.userAgentString, cm, incognito)
        })
        if (items.isNotEmpty()) AlertDialog.Builder(act).setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }.show()
    }
    if (type == both) {
        val h = Handler(Looper.getMainLooper()) { menu(it.data.getString("url"), extra); true }
        web.requestFocusNodeHref(h.obtainMessage())
    } else menu(if (type == link) extra else null, if (type == image) extra else null)
    return true
}

private fun meta(c: Context) = c.getSharedPreferences("meta", 0)

fun logVisit(c: Context, url: String, title: String?) {
    if (!url.startsWith("http")) return
    val old = meta(c).getString(url, "")!!.substringAfter('\t', "")
    meta(c).edit().putString(url, "${System.currentTimeMillis()}\t${title ?: old}").apply()
}

fun clearMeta(c: Context, keep: List<String>) {
    val e = meta(c).edit()
    meta(c).all.keys.filter { it !in keep }.forEach { e.remove(it) }
    e.apply()
}

@Composable
fun Pages(b: Browser, marks: Boolean, done: () -> Unit) {
    val c = LocalContext.current
    var q by remember { mutableStateOf("") }
    fun info(u: String) = meta(c).getString(u, "")!!.split('\t', limit = 2)
    val folders = remember { c.getSharedPreferences("folders", 0) }
    var folder by remember { mutableStateOf("") }
    var changed by remember { mutableIntStateOf(0) }
    fun folderOf(u: String) = changed.let { folders.getString(u, "")!! }
    val names = b.bookmarks.map { folderOf(it) }.filter { it.isNotEmpty() }.distinct()
    val list = (if (marks) b.bookmarks else b.history).filter { u -> (u.contains(q, true) || info(u).getOrElse(1) { "" }.contains(q, true)) &&
        (!marks || folder.isEmpty() || folderOf(u) == folder) }
    Column {
        if (marks) BookmarkTools(b)
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), singleLine = true, placeholder = { Text("Search") })
        if (!marks) Btn("Clear history") { b.clearHistory() }
        else Row(Modifier.horizontalScroll(rememberScrollState())) { (listOf("") + names).forEach { n -> Chip(n.ifEmpty { "सब" }, folder == n) { folder = n } } }
        LazyColumn(Modifier.heightIn(max = 400.dp)) {
            items(list) { u ->
                val i = info(u)
                val date = i[0].toLongOrNull()?.let { java.text.SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(java.util.Date(it)) } ?: ""
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { b.open(u); done() }.padding(16.dp, 8.dp)) {
                        Text(i.getOrElse(1) { "" }.ifBlank { u }, maxLines = 1)
                        Text("$date  $u", maxLines = 1, fontSize = 11.sp)
                    }
                    if (marks) Btn("📁") {
                        val input = EditText(c).apply { setText(folderOf(u)); hint = "Folder का नाम"; setSingleLine() }
                        AlertDialog.Builder(c).setTitle("Folder").setView(input).setNegativeButton("Cancel", null)
                            .setPositiveButton("Save") { _, _ -> folders.edit().putString(u, input.text.toString().trim()).apply(); changed++ }.show()
                    }
                    if (marks) Btn("✕") { b.removeBookmark(u) }
                }
            }
        }
    }
}

@Composable
fun SpeakButton(lines: List<String>) {
    val c = LocalContext.current
    var ready by remember { mutableStateOf(false) }
    var on by remember { mutableStateOf(false) }
    val tts = remember { TextToSpeech(c.applicationContext) { ready = it == TextToSpeech.SUCCESS } }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }
    Btn(if (on) "⏹" else "🔊") {
        if (on) { tts.stop(); on = false }
        else if (ready) {
            val hindi = lines.any { l -> l.any { it in '\u0900'..'\u097F' } }
            tts.language = if (hindi) Locale("hi", "IN") else Locale.US
            lines.flatMap { it.chunked(3500) }.forEachIndexed { n, s -> tts.speak(s, TextToSpeech.QUEUE_ADD, null, "$n") }
            on = true
        }
    }
}

fun screenshot(c: Context, web: WebView) {
    runCatching {
        val bmp = Bitmap.createBitmap(web.width, web.height, Bitmap.Config.RGB_565)
        val canvas = Canvas(bmp)
        canvas.translate(-web.scrollX.toFloat(), -web.scrollY.toFloat())
        web.setLayerType(View.LAYER_TYPE_NONE, null)
        try { web.draw(canvas) } finally { web.setLayerType(View.LAYER_TYPE_HARDWARE, null) }
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "xflox-${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        }
        val uri = c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)!!
        c.contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        Toast.makeText(c, "Screenshot saved to Pictures", Toast.LENGTH_SHORT).show()
    }.onFailure { Toast.makeText(c, "Screenshot failed", Toast.LENGTH_SHORT).show() }
}

fun showQr(c: Context, url: String) {
    runCatching {
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(url, com.google.zxing.BarcodeFormat.QR_CODE, 600, 600)
        val bmp = Bitmap.createBitmap(600, 600, Bitmap.Config.RGB_565)
        for (x in 0 until 600) for (y in 0 until 600) bmp.setPixel(x, y, if (m[x, y]) Color.BLACK else Color.WHITE)
        val view = ImageView(c).apply { setImageBitmap(bmp); adjustViewBounds = true }
        AlertDialog.Builder(c).setView(view).setPositiveButton("Close", null).show()
    }.onFailure { Toast.makeText(c, "Couldn't make a QR for this page", Toast.LENGTH_SHORT).show() }
}

fun editScript(b: Browser) {
    val host = Uri.parse(b.tab.url).host ?: return
    val input = EditText(b.act).apply { setText(b.site.getString("s:$host", "")); hint = "JavaScript"; minLines = 5 }
    AlertDialog.Builder(b.act).setTitle("Script for $host").setMessage("Only paste code you understand. It can read this site's data.")
        .setView(input)
        .setPositiveButton("Save") { _, _ ->
            val code = input.text.toString()
            b.site.edit().apply { if (code.isBlank()) remove("s:$host") else putString("s:$host", code) }.apply()
            b.tab.web.reload()
        }.setNegativeButton("Cancel", null).show()
}

class DlService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val running = Downloads.get(this@DlService).items.count { it.running }
            if (running == 0) stopSelf() else {
                getSystemService(NotificationManager::class.java).notify(1, note(running))
                handler.postDelayed(this, 1000)
            }
        }
    }
    private fun note(n: Int) = Notification.Builder(this, "dl")
        .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Xflox: $n downloading")
        .setOnlyAlertOnce(true).setOngoing(true).build()
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("dl", "Downloads", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, note(1))
        handler.removeCallbacks(tick); handler.postDelayed(tick, 1000)
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }
    override fun onDestroy() { handler.removeCallbacks(tick) }
    override fun onBind(i: Intent?): IBinder? = null
}
