package com.arshfaris.xfloxbrowser

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.concurrent.thread

private fun Context.say(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

fun installApk(c: Context, f: File) {
    if (!c.packageManager.canRequestPackageInstalls()) {
        c.say("Allow installs from this app, then tap Install again")
        c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")))
        return
    }
    val uri = FileProvider.getUriForFile(c, "${c.packageName}.files", f)
    c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

class Dl(val name: String, val url: String, val ua: String, val cookies: CookieManager) {
    var done by mutableLongStateOf(0L)
    var total by mutableLongStateOf(0L)
    var speed by mutableLongStateOf(0L)
    var running by mutableStateOf(false)
    var finished by mutableStateOf(false)
    var failed by mutableStateOf(false)
    @Volatile var job = 0
}

class Downloads private constructor(private val c: Context) {
    companion object {
        private var one: Downloads? = null
        fun get(c: Context) = one ?: Downloads(c.applicationContext).also { one = it }
    }
    private val dir = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)!!
    private val prefs = c.getSharedPreferences("dl", Context.MODE_PRIVATE)
    val items = mutableStateListOf<Dl>()
    private val hidden = mutableSetOf<Dl>()

    init {
        prefs.getString("list", "")!!.lines().map { it.split("\t") }.filter { it.size == 3 }.forEach { (n, u, a) ->
            items.add(Dl(n, u, a, CookieManager.getInstance()).apply {
                finished = File(dir, n).exists()
                done = File(dir, if (finished) n else "$n.part").length()
            })
        }
    }

    private fun save() = prefs.edit().putString("list", items.filter { it !in hidden }.joinToString("\n") { "${it.name}\t${it.url}\t${it.ua}" }).apply()
    fun file(d: Dl) = File(dir, d.name)

    fun start(name: String, url: String, ua: String, cookies: CookieManager, incognito: Boolean) {
        val taken = File(dir, name).exists() || items.any { it.name == name }
        val d = Dl(if (taken) "${System.currentTimeMillis()}-$name" else name, url, ua, cookies)
        if (incognito) hidden.add(d)
        items.add(0, d); save(); resume(d)
    }

    fun pause(d: Dl) { d.job++; d.running = false; d.speed = 0 }
    fun remove(d: Dl) { pause(d); File(dir, d.name).delete(); File(dir, "${d.name}.part").delete(); items.remove(d); save() }

    // Redirects are followed by hand so cookies only go to their own site
    private fun connect(d: Dl, from: Long): HttpURLConnection {
        var u = URL(d.url)
        repeat(6) {
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false; c.connectTimeout = 15000; c.readTimeout = 15000
            c.setRequestProperty("User-Agent", d.ua)
            c.setRequestProperty("Accept-Encoding", "identity")
            d.cookies.getCookie(u.toString())?.let { c.setRequestProperty("Cookie", it) }
            if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
            if (c.responseCode !in 300..399) return c
            u = URL(u, c.getHeaderField("Location"))
        }
        error("Too many redirects")
    }

    fun resume(d: Dl) {
        val job = ++d.job
        d.running = true; d.failed = false
        runCatching { c.startForegroundService(android.content.Intent(c, DlService::class.java)) }
        thread {
            try {
                val part = File(dir, "${d.name}.part")
                var have = part.length()
                val c = connect(d, have)
                val code = c.responseCode
                check(code == 200 || code == 206)
                if (code == 200) have = 0
                d.total = if (c.contentLengthLong < 0) 0 else c.contentLengthLong + have
                if (Plus.holdForWifi(this@Downloads.c, d.total - have)) {
                    c.disconnect()
                    android.os.Handler(android.os.Looper.getMainLooper()).post { this@Downloads.c.say("बड़ी फ़ाइल Wi-Fi पर रुकी है। Wi-Fi लगाकर Resume दबाएँ") }
                    return@thread
                }
                c.inputStream.use { input ->
                    FileOutputStream(part, code == 206).use { out ->
                        val buf = ByteArray(65536)
                        var mark = SystemClock.elapsedRealtime()
                        var bytes = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0 || d.job != job) break
                            out.write(buf, 0, n); have += n; bytes += n
                            val now = SystemClock.elapsedRealtime()
                            if (now - mark >= 1000) { d.speed = bytes * 1000 / (now - mark); d.done = have; bytes = 0; mark = now }
                        }
                    }
                }
                if (d.job == job) {
                    check(d.total == 0L || have >= d.total)
                    check(part.renameTo(file(d)))
                    d.done = have; d.finished = true
                }
            } catch (e: Exception) {
                if (d.job == job) d.failed = true
            } finally {
                if (d.job == job) { d.running = false; d.speed = 0 }
            }
        }
    }
}

@Composable
fun DownloadList(list: Downloads) {
    val c = LocalContext.current
    LazyColumn(Modifier.heightIn(max = 450.dp).padding(horizontal = 16.dp)) {
        item { Btn("Open phone Downloads") { c.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)) } }
        item { Chip("📶 20 MB से बड़ी फ़ाइल सिर्फ़ Wi-Fi पर" + if (Plus.wifiOnly) "  ● On" else "", Plus.wifiOnly) {
            Plus.wifiOnly = !Plus.wifiOnly; Plus.prefs(c).edit().putBoolean("wifi", Plus.wifiOnly).apply() } }
        if (list.items.isEmpty()) item { Text("No downloads yet", Modifier.padding(16.dp)) }
        items(list.items) { d ->
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(d.name, maxLines = 1)
                val state = if (d.finished) "Done" else if (d.failed) "Failed" else if (d.running) "${d.speed / 1024} KB/s" else "Paused"
                Text("$state, ${d.done / 1024} KB" + if (d.total > 0) " of ${d.total / 1024} KB" else "", fontSize = 12.sp)
                if (d.total > 0 && !d.finished) LinearProgressIndicator({ d.done.toFloat() / d.total }, Modifier.fillMaxWidth())
                Row {
                    if (!d.finished) Btn(if (d.running) "Pause" else "Resume") { if (d.running) list.pause(d) else list.resume(d) }
                    if (d.finished && d.name.endsWith(".pdf", true)) Btn("पढ़ें") { Pdf.uri = Uri.fromFile(list.file(d)) }
                    if (d.finished && d.name.endsWith(".zip", true)) Btn("Push to GitHub") { GhOpen.zip = Uri.fromFile(list.file(d)) }
                    if (d.finished && d.name.endsWith(".apk", true)) Btn("Install") { installApk(c, list.file(d)) }
                    if (d.finished) Btn("🔒 छुपाएँ") {
                        thread {
                            // Copy first, so a failure never loses the download
                            val ok = runCatching { list.file(d).copyTo(Private.free(c, d.name)) }.isSuccess
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                if (ok) { list.remove(d); c.say("Private space में भेज दिया") } else c.say("Couldn't hide this file")
                            }
                        }
                    }
                    Btn("Delete") { list.remove(d) }
                }
            }
        }
    }
}

private const val FIELDS = """const p=document.querySelector('input[type=password]');const a=[...document.querySelectorAll('input')];
const u=a.slice(0,a.indexOf(p)).reverse().find(i=>/^(text|email|tel)$/.test(i.type));"""

class Vault(private val act: ComponentActivity) {
    private val prefs = act.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private fun host(w: WebView) = Uri.parse(w.url ?: "").takeIf { it.scheme == "https" }?.host

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("xflox", null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        @Suppress("DEPRECATION")
        g.init(KeyGenParameterSpec.Builder("xflox", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(true).setUserAuthenticationValidityDurationSeconds(30).build())
        return g.generateKey()
    }

    fun unlock(then: () -> Unit) {
        val p = BiometricPrompt.Builder(act).setTitle("Unlock password vault")
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT >= 30) p.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        else p.setDeviceCredentialAllowed(true)
        p.build().authenticate(CancellationSignal(), act.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) {
                runCatching(then).onFailure { act.say("Vault error. Check that a screen lock is set") }
            }
        })
    }

    fun save(w: WebView) {
        val site = host(w) ?: return act.say("Open an https login page first")
        w.evaluateJavascript("(()=>{$FIELDS return p&&p.value?[u?u.value:'',p.value]:null})()") { json ->
            if (json == "null") act.say("Type your login into the page first") else unlock {
                val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
                val blob = Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(c.doFinal(json.toByteArray()), Base64.NO_WRAP)
                prefs.edit().putString(site, blob).apply()
                act.say("Login saved for $site")
            }
        }
    }

    fun fill(w: WebView) {
        val site = host(w)
        val blob = site?.let { prefs.getString(it, null) } ?: return act.say("No saved login for this site")
        unlock {
            if (host(w) != site) return@unlock
            val (iv, data) = blob.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
            val json = String(c.doFinal(data))
            w.evaluateJavascript("(v=>{$FIELDS const s=(e,x)=>{Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(e,x);e.dispatchEvent(new Event('input',{bubbles:true}))};if(u)s(u,v[0]);if(p)s(p,v[1])})($json)", null)
        }
    }

    fun forget(w: WebView) { host(w)?.let { prefs.edit().remove(it).apply(); act.say("Removed") } }
}

fun Browser.readMode() {
    tab.web.evaluateJavascript("[...(document.querySelector('article')||document.querySelector('main')||document.body).querySelectorAll('h1,h2,h3,p,li,pre')].filter(e=>!e.closest('nav,aside,footer')).map(e=>e.innerText.trim()).filter(x=>x)") { r ->
        val a = runCatching { JSONArray(r) }.getOrNull()
        if (a == null || a.length() == 0) toast("No article text found") else reader = List(a.length()) { a.getString(it) }
    }
}

private class Release(val code: Int, val notes: String, val url: String)

private fun latest(): Release? = runCatching {
    val c = URL("https://api.github.com/repos/${BuildConfig.REPO}/releases/latest").openConnection() as HttpURLConnection
    c.connectTimeout = 5000; c.readTimeout = 5000
    val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    val assets = j.getJSONArray("assets")
    val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.first { it.getString("name").endsWith(".apk") }
    Release(j.getString("tag_name").removePrefix("v").toInt(), j.optString("body"), apk.getString("browser_download_url"))
}.getOrNull()

@Composable
fun ProLayer(b: Browser) {
    b.reader?.let { lines ->
        var size by remember { mutableIntStateOf(18) }
        BackHandler { b.reader = null }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Row { Btn("✕") { b.reader = null }; Btn("A−") { if (size > 12) size -= 2 }; Btn("A+") { if (size < 32) size += 2 }; SpeakButton(lines) }
                LazyColumn(Modifier.padding(horizontal = 20.dp)) {
                    items(lines) { Text(it, Modifier.padding(bottom = 14.dp), fontSize = size.sp, lineHeight = (size * 1.6f).sp) }
                }
            }
        }
    }
    Updater()
}

@Composable
private fun Updater() {
    val c = LocalContext.current
    var release by remember { mutableStateOf<Release?>(null) }
    var id by remember { mutableLongStateOf(-1L) }
    var percent by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        if (BuildConfig.REPO.isNotEmpty()) release = withContext(Dispatchers.IO) { latest() }?.takeIf { it.code > BuildConfig.VERSION_CODE }
    }
    val r = release ?: return
    val name = "update-${r.code}.apk"
    val apk = File(c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), name)
    val manager = c.getSystemService(DownloadManager::class.java)
    LaunchedEffect(id) {
        while (id >= 0) {
            var status = DownloadManager.STATUS_FAILED
            manager.query(DownloadManager.Query().setFilterById(id)).use { q ->
                if (q.moveToFirst()) {
                    status = q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val got = q.getLong(q.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val all = q.getLong(q.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    if (all > 0) percent = (got * 100 / all).toInt()
                }
            }
            if (status == DownloadManager.STATUS_SUCCESSFUL) { percent = 100; installApk(c, apk); break }
            if (status == DownloadManager.STATUS_FAILED) { c.say("Update download failed"); id = -1 }
            delay(500)
        }
    }
    Dialog({}, DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Surface(Modifier.glass(true)) {
            Column(Modifier.padding(22.dp)) {
                Text("New version available", fontSize = 22.sp, color = Cyan)
                if (id >= 0) {
                    LinearProgressIndicator({ percent / 100f }, Modifier.fillMaxWidth(), color = Gold)
                    Text("$percent%")
                }
                if (id < 0 || percent == 100) Button({
                    if (percent == 100) installApk(c, apk) else {
                        apk.delete()
                        id = manager.enqueue(DownloadManager.Request(Uri.parse(r.url))
                            .setDestinationInExternalFilesDir(c, Environment.DIRECTORY_DOWNLOADS, name))
                    }
                }) { Text(if (percent == 100) "Install" else "Update Now") }
            }
        }
    }
}
