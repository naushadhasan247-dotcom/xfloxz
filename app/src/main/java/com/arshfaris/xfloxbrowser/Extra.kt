package com.arshfaris.xfloxbrowser

import android.content.Context
import android.net.TrafficStats
import android.net.Uri
import android.os.Process
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

@Composable
fun MenuTile(label: String, action: () -> Unit) {
    val on = label.endsWith("● On")
    val name = label.substringBefore("  ●").substringBefore(":")
    val icons = listOf("AI" to "💬", "Tools" to "🧰", "Swipe" to "↕", "Theme" to "🎨", "Private" to "🔐", "Forward" to "▶", "PDF" to "📕", "Study" to "📚", "Home icons" to "🧩", "Wallpaper" to "🖼", "Data limit" to "📶", "Add shortcut" to "📌", "Max data" to "📉", "AI Studio" to "🚫", "Desktop" to "🖥", "Ad and" to "🛡", "No images" to "🖼", "Ultra" to "⚡", "Dark" to "🌙", "Reload" to "🔄",
        "Find" to "🔍", "Reader" to "📖", "Translate" to "🌐", "Save login" to "🔑", "Autofill" to "✍", "Forget" to "🗑",
        "Save page" to "💾", "Offline" to "📂", "Set as" to "⭐", "Clear" to "🧹", "App lock" to "🔒", "Full" to "⛶",
        "Page zoom" to "🔎", "Virtual" to "🖱", "PC keyboard" to "⌨", "Split" to "◫", "Save as" to "📄", "Site" to "⚙",
        "Data" to "📊", "Backup" to "☁", "Share" to "📤", "Add book" to "➕", "Bookmarks" to "★", "History" to "🕘",
        "Downloads" to "⬇", "Settings" to "🔧", "About" to "ℹ")
    Column(Modifier.padding(4.dp).height(84.dp).glass(on).clickable { action() }.padding(4.dp),
        Arrangement.Center, Alignment.CenterHorizontally) {
        Text(icons.firstOrNull { name.startsWith(it.first) }?.second ?: "•", fontSize = 22.sp)
        Text(name, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2, textAlign = TextAlign.Center)
    }
}

// The system print dialog saves the whole page, not just the visible part
fun savePdf(c: Context, t: Tab) {
    val title = t.title.ifBlank { "page" }
    c.getSystemService(PrintManager::class.java).print(title, t.web.createPrintDocumentAdapter(title), PrintAttributes.Builder().build())
}

@Composable
fun SiteSettings(b: Browser, done: () -> Unit) {
    val host = Uri.parse(b.tab.url).host ?: return
    Column(Modifier.padding(16.dp)) {
        Text(host, color = Cyan)
        @Composable
        fun line(label: String, on: Boolean, key: String, value: Boolean) =
            Text((if (on) "● " else "○ ") + label, Modifier.fillMaxWidth().clickable { b.flip(key, value); done() }.padding(vertical = 14.dp))
        line("Desktop mode", b.tab.desktop, "d:$host", !b.tab.desktop)
        val adsOff = b.site.getBoolean("a:$host", false)
        line("Ad blocker on this site", !adsOff, "a:$host", !adsOff)
        val jsOff = b.site.getBoolean("j:$host", false)
        line("JavaScript", !jsOff, "j:$host", !jsOff)
    }
}

// Traffic counters restart with the phone, so usage is added up in samples
fun sampleData(c: Context) {
    val p = c.getSharedPreferences("data", 0)
    val uid = Process.myUid()
    val now = TrafficStats.getUidRxBytes(uid) + TrafficStats.getUidTxBytes(uid)
    val last = p.getLong("last", -1)
    val day = LocalDate.now().toString()
    val add = if (last < 0) 0L else if (now >= last) now - last else now
    p.edit().putLong("last", now).putLong(day, p.getLong(day, 0) + add).apply()
}

@Composable
fun DataReport() {
    val c = LocalContext.current
    val (today, month) = remember {
        sampleData(c)
        val p = c.getSharedPreferences("data", 0)
        val d = LocalDate.now().toString()
        p.getLong(d, 0) to p.all.filterKeys { it.startsWith(d.take(7)) }.values.sumOf { it as Long }
    }
    Column(Modifier.padding(24.dp)) {
        Text("Today: %.1f MB".format(today / 1048576.0), fontSize = 22.sp, color = Cyan)
        Text("This month: %.1f MB".format(month / 1048576.0), fontSize = 22.sp, color = Gold)
        Text("Approximate. Counted from when this feature was installed.", fontSize = 12.sp)
    }
}

@Composable
fun Backup(b: Browser) {
    val c = LocalContext.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            val json = JSONObject().put("bookmarks", JSONArray(b.bookmarks)).put("shortcuts", JSONArray(b.shortcuts))
            c.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toString().toByteArray()) }
            b.toast("Backup saved")
        }.onFailure { b.toast("Backup failed") }
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val json = JSONObject(c.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
            fun list(k: String) = json.getJSONArray(k).let { a -> List(a.length()) { a.getString(it) } }
                .filter { it.startsWith("http://") || it.startsWith("https://") }
            b.importLists(list("bookmarks"), list("shortcuts"))
            b.toast("Restored")
        }.onFailure { b.toast("This isn't a valid backup file") }
    }
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text("Backs up bookmarks and shortcuts. Passwords are not included.")
        Row {
            Btn("Save backup") { save.launch("xflox-backup.json") }
            Btn("Restore") { load.launch(arrayOf("*/*")) }
        }
    }
}
