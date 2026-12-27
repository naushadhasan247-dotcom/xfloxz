package com.arshfaris.xfloxbrowser

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.net.URL
import kotlin.concurrent.thread

// Peter Lowe's ad server list, refreshed weekly
class AdList(c: Context) {
    private val file = File(c.filesDir, "adhosts.txt")
    @Volatile private var hosts = emptySet<String>()

    init {
        thread {
            runCatching { if (file.exists()) hosts = parse(file.readText()) }
            if (System.currentTimeMillis() - file.lastModified() > 7 * 86_400_000L) runCatching {
                val text = URL("https://pgl.yoyo.org/adservers/serverlist.php?hostformat=nohtml&showintro=0&mimetype=plaintext").readText()
                val fresh = parse(text)
                if (fresh.size > 100) { file.writeText(text); hosts = fresh }
            }
        }
    }

    private fun parse(t: String) = t.lineSequence().map { it.trim() }.filter { '.' in it && ' ' !in it }.toHashSet()
    fun has(host: String) = generateSequence(host) { it.substringAfter('.', "").ifEmpty { null } }.any { it in hosts }
}

private fun pages(c: Context) = File(c.filesDir, "offline").apply { mkdirs() }

fun Browser.savePage() {
    if (tab.home || tab.incognito) return toast("Open a normal (not incognito) page first")
    val name = tab.title.replace(Regex("[^\\p{L}\\p{M}\\p{N} ]"), "").trim().take(40)
    val file = File(pages(tab.web.context), "$name ${System.currentTimeMillis() % 100000}.mht")
    tab.web.saveWebArchive(file.path, false) { toast(if (it != null) "Saved for offline" else "Couldn't save this page") }
}

@Composable
fun OfflineList(b: Browser, done: () -> Unit) {
    val c = LocalContext.current
    var files by remember { mutableStateOf(pages(c).listFiles().orEmpty().toList()) }
    LazyColumn(Modifier.heightIn(max = 450.dp)) {
        if (files.isEmpty()) item { Text("No saved pages yet", Modifier.padding(24.dp)) }
        items(files) { f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(f.nameWithoutExtension, Modifier.weight(1f).clickable {
                    // Saved pages open in their own tab with scripts off
                    b.newTab(); b.tab.home = false
                    b.tab.web.settings.javaScriptEnabled = false
                    b.tab.web.settings.allowFileAccess = true
                    b.tab.web.loadUrl(Uri.fromFile(f).toString()); done()
                }.padding(16.dp), maxLines = 1)
                Btn("✕") { f.delete(); files = files - f }
            }
        }
    }
}

fun makeDefault(a: Activity) {
    val roles = a.getSystemService(RoleManager::class.java)
    if (roles.isRoleHeld(RoleManager.ROLE_BROWSER)) AlertDialog.Builder(a).setMessage("Xflox is already your default browser").show()
    else @Suppress("DEPRECATION") a.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER), 7)
}

fun confirmClear(a: Activity, b: Browser) {
    AlertDialog.Builder(a).setTitle("Clear browsing data?")
        .setMessage("Removes history, cookies and cache. You will be signed out of websites. Bookmarks and saved passwords stay.")
        .setPositiveButton("Clear") { _, _ ->
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
            b.tabs.forEach { it.web.clearCache(true); it.web.clearHistory() }
            b.closeAll(); b.closed.clear(); b.clearHistory(); b.saveTabs(); Usage.clear(a)
            b.toast("Browsing data cleared")
        }
        .setNegativeButton("Cancel", null).show()
}

@Composable
fun LockScreen(b: Browser) {
    val c = LocalContext.current
    fun open() {
        // If the phone's screen lock was removed, don't lock the user out
        if (!c.getSystemService(KeyguardManager::class.java).isDeviceSecure) b.locked = false
        else b.vault.unlock { b.locked = false }
    }
    LaunchedEffect(Unit) { open() }
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("Xflox is locked", color = Cyan)
        Button({ open() }, Modifier.padding(16.dp)) { Text("Unlock") }
    }
}
