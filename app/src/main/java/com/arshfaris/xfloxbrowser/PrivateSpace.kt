package com.arshfaris.xfloxbrowser

import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.WindowManager
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

object Private {
    var open by mutableStateOf(false)
    // The file picker and viewers put the app in the background; that must not lock the space
    var away = false

    fun folder(c: Context) = File(c.filesDir, "vault").apply { mkdirs() }

    fun free(c: Context, name: String): File {
        val clean = name.replace('/', '_').takeLast(100).ifBlank { "file" }
        val f = File(folder(c), clean)
        return if (f.exists()) File(folder(c), "${System.currentTimeMillis() % 100000}-$clean") else f
    }

    fun enter(b: Browser) {
        if (!b.act.getSystemService(KeyguardManager::class.java).isDeviceSecure) b.toast("पहले फ़ोन में PIN या fingerprint lock लगाएँ")
        else b.vault.unlock { open = true }
    }
}

private fun import(c: Context, uri: Uri) {
    var name = "file"
    c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) ?: name }
    val target = Private.free(c, name)
    val part = File(c.cacheDir, "vault.part")
    c.contentResolver.openInputStream(uri)!!.use { i -> part.outputStream().use { i.copyTo(it) } }
    if (!part.renameTo(target)) error("Couldn't save")
}

private fun mimeOf(f: File) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"

private fun export(c: Context, f: File) {
    val v = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, f.name) }
    val u = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
    c.contentResolver.openOutputStream(u)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
}

@Composable
fun PrivateScreen(b: Browser) {
    if (!Private.open) return
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf(listOf<File>()) }
    var view by remember { mutableStateOf<File?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    fun refresh() { files = Private.folder(c).listFiles().orEmpty().sortedByDescending { it.lastModified() } }
    LaunchedEffect(Unit) { refresh() }
    // No screenshots, and nothing visible in the recent apps list
    DisposableEffect(Unit) {
        b.act.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { b.act.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    BackHandler { if (view != null) view = null else if (note != null) note = null else Private.open = false }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        Private.away = false
        if (uris.isNotEmpty()) scope.launch {
            val ok = withContext(Dispatchers.IO) { uris.count { runCatching { import(c, it) }.isSuccess } }
            refresh(); b.toast("$ok फ़ाइल छुपाई गई। असली कॉपी gallery/files से खुद delete करें")
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Btn("✕") { Private.open = false }
                Text("🔐 Private Space", fontSize = 20.sp, color = Cyan)
            }
            val shown = view
            val writing = note
            if (shown != null) {
                Btn("‹ ${shown.name}") { view = null }
                val picture = remember(shown) {
                    if (!mimeOf(shown).startsWith("image/")) null else {
                        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(shown.path, size)
                        BitmapFactory.decodeFile(shown.path, BitmapFactory.Options().apply { inSampleSize = maxOf(1, maxOf(size.outWidth, size.outHeight) / 1600) })
                    }
                }
                if (picture != null) Image(picture.asImageBitmap(), shown.name, Modifier.fillMaxSize())
                else {
                    val text = remember(shown) { if (shown.length() > 200_000) "" else shown.readText() }
                    SelectionContainer { Text(text, Modifier.verticalScroll(rememberScrollState())) }
                }
            } else if (writing != null) {
                OutlinedTextField(writing, { note = it }, Modifier.fillMaxWidth().weight(1f), label = { Text("Private note") })
                Button({
                    if (writing.isNotBlank()) Private.free(c, writing.lineSequence().first().take(30).trim() + ".txt").writeText(writing)
                    note = null; refresh()
                }) { Text("Save") }
            } else {
                Row {
                    Chip("🕶 Private tab", true) {
                        val before = b.tabs.size
                        b.newTab(true)
                        if (b.tabs.size > before) Private.open = false
                    }
                    Chip("➕ फ़ाइल छुपाएँ") { Private.away = true; pick.launch(arrayOf("*/*")) }
                    Chip("📝 Note") { note = "" }
                }
                Text("फ़ाइलें सिर्फ़ इस app के अंदर रहती हैं। App uninstall या data clear करने पर मिट जाएँगी।", fontSize = 11.sp, color = Muted)
                LazyColumn(Modifier.weight(1f)) {
                    if (files.isEmpty()) item { Text("अभी कुछ नहीं है", Modifier.padding(24.dp)) }
                    items(files) { f ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).glass().padding(10.dp)) {
                            Text(f.name, Modifier.fillMaxWidth().clickable {
                                val type = mimeOf(f)
                                if (type.startsWith("image/") || type.startsWith("text/")) view = f else {
                                    Private.away = true
                                    val uri = FileProvider.getUriForFile(c, "${c.packageName}.files", f)
                                    runCatching { c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                                        .onFailure { Private.away = false; b.toast("इसे खोलने वाला app नहीं मिला") }
                                }
                            }, maxLines = 1)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${(f.length() + 1023) / 1024} KB", Modifier.weight(1f), fontSize = 11.sp, color = Muted)
                                Btn("⬇") {
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) { runCatching { export(c, f) }.isSuccess }
                                        b.toast(if (ok) "Downloads में कॉपी हो गई" else "Export failed")
                                    }
                                }
                                Btn("🗑") {
                                    AlertDialog.Builder(b.act).setMessage("${f.name} हमेशा के लिए मिटाएँ?")
                                        .setPositiveButton("मिटाएँ") { _, _ -> f.delete(); refresh() }.setNegativeButton("Cancel", null).show()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
