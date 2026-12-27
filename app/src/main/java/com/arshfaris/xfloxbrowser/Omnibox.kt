package com.arshfaris.xfloxbrowser

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private fun suggest(q: String): List<String> = runCatching {
    val c = URL("https://suggestqueries.google.com/complete/search?client=firefox&ie=utf-8&oe=utf-8&q=" +
        URLEncoder.encode(q, "UTF-8")).openConnection() as HttpURLConnection
    c.connectTimeout = 3000; c.readTimeout = 3000
    val a = JSONArray(c.inputStream.bufferedReader().use { it.readText() }).getJSONArray(1)
    List(minOf(a.length(), 6)) { a.getString(it) }
}.getOrDefault(emptyList())

@Composable
fun Omnibox(b: Browser, t: Tab) {
    var text by remember(t, t.url, t.home) { mutableStateOf(if (t.home) "" else t.url) }
    var typed by remember(t, t.url, t.home) { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var online by remember { mutableStateOf(emptyList<String>()) }
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val q = text.trim()
    val open = typed && focused && q.isNotEmpty()

    // Keystrokes are not sent to Google in Incognito or while typing an address
    LaunchedEffect(q, open, t.incognito) {
        online = emptyList()
        if (open && !t.incognito && asUrl(q) == null && "://" !in q) {
            delay(250)
            online = withContext(Dispatchers.IO) { suggest(q) }
        }
    }
    fun go(s: String) { typed = false; focus.clearFocus(); b.open(s) }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK)
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { go(it) }
    }
    fun speak() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        runCatching { voice.launch(i) }.onFailure { b.toast("Voice search isn't available on this phone") }
    }
    fun scan() {
        GmsBarcodeScanning.getClient(context).startScan()
            .addOnSuccessListener { code ->
                val v = code.rawValue?.trim().orEmpty()
                // Only web links open at once; anything else waits in the bar
                if (v.startsWith("http://", true) || v.startsWith("https://", true)) go(v) else text = v
            }
            .addOnFailureListener { b.toast("Scanner not ready. Check Google Play services and try again") }
    }

    BackHandler(open) { focus.clearFocus() }
    @Composable
    fun Suggestions() {
        if (open) {
            val saved = (b.bookmarks + b.history).distinct().filter { it.contains(q, true) }.take(3)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp), reverseLayout = !Theme.topBar) {
                items(saved.map { "★ " to it } + online.map { "⌕ " to it }) { (icon, s) ->
                    Text(icon + s, Modifier.fillMaxWidth().clickable { go(s) }.padding(18.dp, 11.dp), maxLines = 1)
                }
            }
        }
    }
    @Composable
    fun Icon(s: String, action: () -> Unit) = Text(s, Modifier.clickable { action() }.padding(8.dp))
    // Suggestions open away from the screen edge the bar sits on
    if (!Theme.topBar) Suggestions()
    OutlinedTextField(text, { text = it; typed = true },
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).onFocusChanged { focused = it.isFocused },
        singleLine = true,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(30.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Cyan, unfocusedBorderColor = Gold.copy(.6f),
            focusedContainerColor = Panel, unfocusedContainerColor = Panel),
        placeholder = { Text(if (t.incognito) "Incognito search or URL" else "Search or type URL", maxLines = 1) },
        trailingIcon = {
            Row {
                if (focused && text.isNotEmpty()) Icon("✕") { text = ""; typed = true }
                Icon("🎤") { speak() }
                Icon("▣") { scan() }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { if (q.isNotEmpty()) go(q) }))
    if (Theme.topBar) Suggestions()
}
