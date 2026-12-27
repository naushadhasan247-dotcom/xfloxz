@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.arshfaris.xfloxbrowser

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import android.speech.RecognizerIntent
import android.util.Xml
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalTime

private fun download(url: String): ByteArray {
    val x = URL(url).openConnection() as HttpURLConnection
    x.connectTimeout = 8000; x.readTimeout = 8000
    return x.inputStream.use { it.readBytes() }
}

// A site's own icon, fetched once and then kept on the phone
@Composable
private fun SiteIcon(host: String, modifier: Modifier) {
    val c = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, host) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val f = File(File(c.filesDir, "icons").apply { mkdirs() }, "$host.png")
                if (!f.exists()) f.writeBytes(download("https://www.google.com/s2/favicons?domain=$host&sz=128"))
                BitmapFactory.decodeFile(f.path)
            }.getOrNull()
        }
    }
    val got = bitmap
    if (got != null) Image(got.asImageBitmap(), host, modifier.clip(RoundedCornerShape(8.dp)))
    else Box(modifier, Alignment.Center) { Text(host.removePrefix("m.").take(1).uppercase(), fontSize = 26.sp, color = Cyan, fontWeight = FontWeight.Bold) }
}

@Composable
private fun Clock() {
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalTime.now(); delay(1000) } }
    val face = Panel2
    val hands = Fg
    val rim = Neon
    val tick = Muted
    Canvas(Modifier.size(50.dp)) {
        val r = size.minDimension / 2
        fun at(turn: Float, length: Float): Offset {
            val a = turn * 2 * Math.PI - Math.PI / 2
            return Offset(center.x + (Math.cos(a) * r * length).toFloat(), center.y + (Math.sin(a) * r * length).toFloat())
        }
        drawCircle(rim, r, alpha = .25f)
        drawCircle(face, r * .88f)
        drawCircle(rim, r * .9f, style = Stroke(1.5.dp.toPx()))
        for (i in 0 until 12) drawLine(tick, at(i / 12f, .66f), at(i / 12f, .76f), 1.dp.toPx())
        drawLine(hands, center, at((now.hour % 12 + now.minute / 60f) / 12f, .42f), 2.5.dp.toPx(), StrokeCap.Round)
        drawLine(hands, center, at(now.minute / 60f, .62f), 1.8.dp.toPx(), StrokeCap.Round)
        drawLine(Color(0xFFFF5C6C), center, at(now.second / 60f, .68f), 1.dp.toPx(), StrokeCap.Round)
    }
}

private fun weather(place: String): String {
    val g = JSONObject(String(download("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + URLEncoder.encode(place, "UTF-8"))))
        .getJSONArray("results").getJSONObject(0)
    val w = JSONObject(String(download("https://api.open-meteo.com/v1/forecast?latitude=${g.getDouble("latitude")}&longitude=${g.getDouble("longitude")}&current=temperature_2m,weather_code")))
        .getJSONObject("current")
    val code = w.getInt("weather_code")
    val (icon, word) = when (code) {
        0, 1 -> "sun" to "साफ़"
        2, 3 -> "cloud" to "बादल"
        45, 48 -> "cloud" to "कोहरा"
        in 71..77, 85, 86 -> "cloud" to "बर्फ़"
        else -> "rain" to "बारिश"
    }
    return "$icon|${Math.round(w.getDouble("temperature_2m"))}°C • $word"
}

private class News(val title: String, val source: String, val link: String)

private fun topNews(): News {
    val p = Xml.newPullParser()
    p.setInput(download("https://news.google.com/rss?hl=hi&gl=IN&ceid=IN:hi").inputStream(), "UTF-8")
    var inside = false
    var title = ""
    var link = ""
    while (p.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
        if (p.eventType == org.xmlpull.v1.XmlPullParser.START_TAG) when {
            p.name == "item" -> inside = true
            inside && p.name == "title" -> title = p.nextText()
            inside && p.name == "link" -> link = p.nextText()
        }
        if (p.eventType == org.xmlpull.v1.XmlPullParser.END_TAG && p.name == "item") break
    }
    if (title.isEmpty()) error("No news")
    return News(title.substringBeforeLast(" - "), title.substringAfterLast(" - ", "Google News"), link)
}

@Composable
private fun LiveCard(b: Browser) {
    val c = LocalContext.current
    val p = remember { c.getSharedPreferences("live", 0) }
    var city by remember { mutableStateOf(p.getString("city", "Delhi")!!) }
    var sky by remember { mutableStateOf(p.getString("sky", "cloud|—")!!) }
    var title by remember { mutableStateOf(p.getString("title", "खबर देखने के लिए दबाएँ")!!) }
    var source by remember { mutableStateOf(p.getString("source", "Google News")!!) }
    var ask by remember { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(city, again) {
        // Fetch at most every 30 minutes; with Max data saver only when tapped
        val fresh = System.currentTimeMillis() - p.getLong("at", 0) < 1_800_000 && p.getString("for", "") == city
        if (again == 0 && (fresh || b.maxSave)) return@LaunchedEffect
        withContext(Dispatchers.IO) { runCatching { weather(city) } }.onSuccess { sky = it; p.edit().putString("sky", it).putString("for", city).apply() }
        withContext(Dispatchers.IO) { runCatching { topNews() } }.onSuccess {
            title = it.title; source = it.source
            p.edit().putString("title", it.title).putString("source", it.source).putString("link", it.link).putLong("at", System.currentTimeMillis()).apply()
        }
    }
    val shape = RoundedCornerShape(22.dp)
    Row(Modifier.fillMaxWidth().height(132.dp).clip(shape).background(Brush.linearGradient(listOf(Cyan.copy(.10f), Fg.copy(.04f), Gold.copy(.14f))))
        .border(1.dp, Fg.copy(.16f), shape).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(96.dp).clickable { ask = true }, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Live Weather", fontSize = 11.sp, color = Muted)
            LineIcon(sky.substringBefore('|'), Modifier.padding(vertical = 8.dp).size(46.dp))
            Text(sky.substringAfter('|'), fontSize = 12.sp, maxLines = 1)
            Text(city, fontSize = 10.sp, color = Muted, maxLines = 1)
        }
        Box(Modifier.padding(horizontal = 12.dp).width(1.dp).fillMaxHeight().background(Fg.copy(.15f)))
        Column(Modifier.weight(1f).clickable { val link = p.getString("link", "")!!; if (link.isEmpty()) again++ else b.open(link) }) {
            Text("Trending Now", fontSize = 11.sp, color = Muted)
            Text(title, Modifier.padding(vertical = 4.dp), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text("$source  ⟳", Modifier.clickable { again++ }, fontSize = 11.sp, color = Muted, maxLines = 1)
        }
        Box(Modifier.padding(start = 8.dp).size(58.dp).clip(RoundedCornerShape(14.dp)).background(Brush.radialGradient(listOf(Gold.copy(.55f), Ink))), Alignment.Center) {
            LineIcon("chip", Modifier.size(40.dp))
        }
    }
    if (ask) {
        var input by remember { mutableStateOf(city) }
        AlertDialog(onDismissRequest = { ask = false }, title = { Text("आपका शहर") },
            text = { OutlinedTextField(input, { input = it }, singleLine = true) },
            confirmButton = { TextButton({ if (input.isNotBlank()) { city = input.trim(); p.edit().putString("city", city).apply(); again++ }; ask = false }) { Text("Save") } })
    }
}

@Composable
private fun RowScope.Tile(label: String, onClick: () -> Unit, onLong: () -> Unit = {}, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(19.dp)
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(66.dp).clip(shape).background(Brush.linearGradient(listOf(Fg.copy(.13f), Fg.copy(.03f))))
            .border(1.dp, Brush.linearGradient(listOf(Fg.copy(.30f), Fg.copy(.06f))), shape).combinedClickable(onLongClick = onLong) { onClick() }, Alignment.Center) { content() }
        Text(label, Modifier.padding(top = 7.dp), fontSize = 12.sp, maxLines = 1)
    }
}

object Games {
    var open by mutableStateOf(false)
}

@Composable
fun NeoHome(b: Browser, sheet: (String) -> Unit) {
    val c = LocalContext.current
    val t = b.tab
    val focus = LocalFocusManager.current
    var q by remember(t) { mutableStateOf("") }
    fun go(s: String) { if (s.isNotBlank()) { focus.clearFocus(); q = ""; b.open(s) } }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { if (!Plus.command(b, it, sheet)) go(it) }
    }
    val glow = Cyan
    val wall = Plus.wallpaper
    Box(Modifier.fillMaxSize().background(Ink)) {
    if (wall != null) {
        Image(wall, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Ink.copy(.55f)))
    }
    Column(Modifier.fillMaxSize()
        .background(Brush.radialGradient(listOf(glow.copy(.16f), Color.Transparent), Offset(900f, 0f), 1100f))
        .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp)) {

        Row(verticalAlignment = Alignment.CenterVertically) {
            Clock()
            Text("X", Modifier.padding(start = 12.dp), fontSize = 36.sp, fontWeight = FontWeight.Black, style = LocalTextStyle.current.copy(brush = Neon))
            Text(" FLOX", fontSize = 25.sp, fontWeight = FontWeight.Black, style = LocalTextStyle.current.copy(brush = Neon), maxLines = 1)
            Spacer(Modifier.weight(1f))
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(Fg.copy(.08f)).border(1.dp, Fg.copy(.14f), RoundedCornerShape(12.dp))
                .clickable { sheet("data") }.padding(9.dp, 5.dp), verticalAlignment = Alignment.CenterVertically) {
                LineIcon("shield", Modifier.size(22.dp))
                Column(Modifier.padding(start = 6.dp)) {
                    Text(if (b.blockedCount > 99) "99+" else "${b.blockedCount}", fontSize = 12.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold)
                    Text("Blocked", fontSize = 10.sp, lineHeight = 11.sp, color = Muted)
                }
            }
            LineIcon("person", Modifier.padding(start = 10.dp).size(32.dp).clip(CircleShape).clickable { sheet("menu") }, Muted)
        }

        Spacer(Modifier.height(64.dp))
        val pill = RoundedCornerShape(32.dp)
        Row(Modifier.fillMaxWidth().height(58.dp).neonGlow().clip(pill).background(Fg.copy(.07f)).border(1.5.dp, Neon, pill)
            .padding(start = 18.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            LineIcon("search", Modifier.size(24.dp), Muted)
            Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                if (q.isEmpty()) Text("Search or ask AI...", color = Muted, maxLines = 1, fontSize = 15.sp)
                BasicTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true,
                    textStyle = LocalTextStyle.current.copy(color = Fg, fontSize = 16.sp), cursorBrush = SolidColor(Cyan),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go(q) }))
            }
            Row(Modifier.clip(pill).background(Gold.copy(.18f)).border(1.dp, Neon, pill)
                .clickable { focus.clearFocus(); if (q.isNotBlank()) { Ai.draft = q; q = "" }; Ai.open = true }.padding(12.dp, 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                LineIcon("spark", Modifier.size(17.dp))
                Text(" AI", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            LineIcon("mic", Modifier.padding(start = 10.dp).size(30.dp).clickable {
                runCatching { voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)) }
                    .onFailure { b.toast("Voice not available") }
            }.padding(3.dp), Muted)
            LineIcon("scan", Modifier.padding(start = 6.dp).size(30.dp).clickable {
                GmsBarcodeScanning.getClient(c).startScan().addOnSuccessListener { code ->
                    val v = code.rawValue?.trim().orEmpty()
                    if (v.startsWith("http://", true) || v.startsWith("https://", true)) b.open(v) else q = v
                }.addOnFailureListener { b.toast("Scanner not ready") }
            }.padding(3.dp), Muted)
        }

        Spacer(Modifier.height(34.dp))
        Plus.tiles.chunked(4).forEachIndexed { n, row ->
            if (n > 0) Spacer(Modifier.height(20.dp))
            Row {
                row.forEach { id ->
                    val name = TILES.first { it.first == id }.second
                    val edit = { sheet("icons") }
                    when (id) {
                        "youtube" -> Tile(name, { b.open("https://m.youtube.com") }, edit) { SiteIcon("youtube.com", Modifier.size(36.dp)) }
                        "google" -> Tile(name, { b.open("https://www.google.com") }, edit) { SiteIcon("google.com", Modifier.size(36.dp)) }
                        "instagram" -> Tile(name, { b.open("https://www.instagram.com") }, edit) { SiteIcon("instagram.com", Modifier.size(36.dp)) }
                        "aistudio" -> Tile(name, { b.open("https://aistudio.google.com") }, edit) { LineIcon("spark", Modifier.size(36.dp)) }
                        "games" -> Tile(name, { Games.open = true }, edit) { LineIcon("games", Modifier.size(38.dp)) }
                        "downloads" -> Tile(name, { sheet("dl") }, edit) { LineIcon("download", Modifier.size(36.dp)) }
                        "vpn" -> Tile(name, { runCatching { c.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }.onFailure { b.toast("VPN settings नहीं खुली") } }, edit) { LineIcon("vpn", Modifier.size(36.dp)) }
                        else -> Tile(name, { b.open("https://news.google.com/?hl=hi&gl=IN&ceid=IN:hi") }, edit) { LineIcon("news", Modifier.size(36.dp)) }
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }

        Spacer(Modifier.height(24.dp))
        LiveCard(b)

        var used by remember { mutableLongStateOf(0L) }
        LaunchedEffect(Unit) { while (true) { used = Usage.today(c); delay(3000) } }
        Text("📊 आज ${dataSize(used)} डेटा  •  site-wise देखें ›", Modifier.align(Alignment.CenterHorizontally).clickable { sheet("data") }.padding(12.dp),
            fontSize = 12.sp, color = Muted)

        // Shortcuts the user added; long-press removes one
        b.shortcuts.chunked(4).forEach { row ->
            Row(Modifier.padding(top = 12.dp)) {
                row.forEach { url ->
                    val host = Uri.parse(url).host ?: url
                    Tile(host.removePrefix("www."), { b.open(url) }) { SiteIcon(host, Modifier.size(36.dp)) }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
    }

private const val GAME = """<!doctype html><meta name=viewport content="width=device-width,initial-scale=1,user-scalable=no">
<style>body{margin:0;background:#070b11;color:#fff;font:18px sans-serif;text-align:center;touch-action:none}
canvas{border:2px solid #38d9f5;border-radius:12px;box-shadow:0 0 24px #38d9f566}</style>
<h3>Snake &nbsp; <span id=s>0</span></h3><canvas id=c></canvas><p>स्वाइप करके घुमाएँ • हारने पर tap करें</p>
<script>const n=18,c=document.getElementById('c'),g=c.getContext('2d'),z=Math.floor(Math.min(innerWidth-30,innerHeight-170)/n);c.width=c.height=z*n;
let b,d,next,f,over;function food(){do f=[Math.random()*n|0,Math.random()*n|0];while(b.some(p=>p[0]==f[0]&&p[1]==f[1]))}
function start(){b=[[5,9],[4,9],[3,9]];d=next=[1,0];over=false;food();document.getElementById('s').textContent=0}
function step(){if(over)return;d=next;const h=[b[0][0]+d[0],b[0][1]+d[1]],eat=h[0]==f[0]&&h[1]==f[1];if(!eat)b.pop();
if(h[0]<0||h[1]<0||h[0]>=n||h[1]>=n||b.some(p=>p[0]==h[0]&&p[1]==h[1])){over=true;return}b.unshift(h);if(eat){document.getElementById('s').textContent=b.length-3;food()}
g.clearRect(0,0,c.width,c.height);g.fillStyle='#ff5c8a';g.fillRect(f[0]*z+2,f[1]*z+2,z-4,z-4);g.fillStyle='#38d9f5';b.forEach(p=>g.fillRect(p[0]*z+1,p[1]*z+1,z-2,z-2))}
let x,y;addEventListener('touchstart',e=>{x=e.touches[0].clientX;y=e.touches[0].clientY});
addEventListener('touchend',e=>{if(over)return start();const a=e.changedTouches[0].clientX-x,k=e.changedTouches[0].clientY-y;if(Math.max(Math.abs(a),Math.abs(k))<20)return;
const m=Math.abs(a)>Math.abs(k)?[Math.sign(a),0]:[0,Math.sign(k)];if(m[0]!=-d[0]||m[1]!=-d[1])next=m});start();setInterval(step,150)</script>"""

// Built in, so it uses no data at all
@Composable
fun GameScreen() {
    if (!Games.open) return
    BackHandler { Games.open = false }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Btn("✕ Games") { Games.open = false }
            AndroidView({ android.webkit.WebView(it).apply { settings.javaScriptEnabled = true; settings.allowFileAccess = false
                loadDataWithBaseURL(null, GAME, "text/html", "utf-8", null) } }, Modifier.weight(1f).fillMaxWidth(), onRelease = { it.destroy() })
        }
    }
}
