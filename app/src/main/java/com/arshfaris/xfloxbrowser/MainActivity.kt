@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.arshfaris.xfloxbrowser

import android.app.DownloadManager
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.FrameLayout
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

class MainActivity : ComponentActivity() {
    private lateinit var b: Browser
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        Theme.load(this)
        Plus.load(this)
        b = Browser(this)
        sampleData(this)
        if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 9)
        intent?.takeIf { !zipIn(it) }?.dataString?.let { if (b.tab.url.isNotEmpty()) b.newTab(); b.open(it) }
        if (intent?.getBooleanExtra("webapp", false) == true) b.focusMode = true
        setContent {
            XfloxTheme(b.dark) {
                Surface(Modifier.fillMaxSize()) { if (b.locked) LockScreen(b) else { App(b); ProLayer(b); ChatScreen(b); DevTools(b); PrivateScreen(b); GameScreen(); PdfScreen(); Splash() } }
            }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); if (zipIn(intent)) return; intent.dataString?.let { b.newTab(); b.open(it); b.focusMode = intent.getBooleanExtra("webapp", false) } }
    override fun onPause() { super.onPause(); if (!isInPictureInPictureMode) b.tab.web.onPause(); CookieManager.getInstance().flush() }
    // A ZIP shared or opened from a file manager goes to the GitHub push screen
    private fun zipIn(i: Intent): Boolean {
        @Suppress("DEPRECATION")
        val uri = when {
            i.action == Intent.ACTION_SEND -> i.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
            i.action == Intent.ACTION_VIEW && i.data?.scheme == "content" && i.type?.contains("zip") == true -> i.data
            else -> null
        } ?: return false
        if (uri.scheme != "content") return false
        GhOpen.zip = uri
        return true
    }
    private var leftAt = 0L
    override fun onStop() { super.onStop(); if (!Private.away) Private.open = false; Ai.pause(); b.tab.web.onPause(); b.saveTabs(); sampleData(this); leftAt = android.os.SystemClock.elapsedRealtime() }
    override fun onStart() {
        super.onStart()
        if (leftAt > 0 && android.os.SystemClock.elapsedRealtime() - leftAt > 180000) Private.open = false
        if (b.lockOn && leftAt > 0 && android.os.SystemClock.elapsedRealtime() - leftAt > 30000) {
            if (b.fullscreen != null) b.exitFullscreen()
            b.locked = true
        }
    }
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (b.fullscreen != null) runCatching { enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build()) }
    }
    override fun onResume() { super.onResume(); Private.away = false; b.tab.web.onResume(); Ai.resume() }
    override fun onDestroy() { Ai.destroy(); super.onDestroy() }
}

@Composable
fun App(b: Browser) {
    val t = b.tab
    var sheet by remember { mutableStateOf("") }
    var find by remember { mutableStateOf<String?>(null) }
    val act = androidx.compose.ui.platform.LocalContext.current as ComponentActivity
    LaunchedEffect(GhOpen.zip) { if (GhOpen.zip != null) sheet = "gh" }
    LaunchedEffect(b.focusMode) { if (!b.focusMode) act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    BackHandler {
        when {
            b.fullscreen != null -> b.exitFullscreen()
            b.focusMode -> b.focusMode = false
            find != null -> { t.web.clearMatches(); find = null }
            !t.home && t.web.canGoBack() -> t.web.goBack()
            !t.home -> t.home = true
            else -> act.moveTaskToBack(true)
        }
    }
    LaunchedEffect(Theme.picker) { if (Theme.picker) { sheet = "theme"; Theme.picker = false } }
    LaunchedEffect(Plus.selected) {
        val text = Plus.selected ?: return@LaunchedEffect
        Ai.draft = "इसे आसान हिंदी में समझाओ और अनुवाद करो:\n\n$text"
        Ai.open = true; Plus.selected = null
    }
    val pdfPick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { u -> if (u != null) Pdf.uri = u }
    // The menu sheet sits above everything, so close it when the PDF reader opens
    LaunchedEffect(Pdf.uri) { if (Pdf.uri != null) sheet = "" }
    // The new home has its own search pill, so the address bar is hidden there
    val neo = t.home && Theme.layout == "neo"
    LaunchedEffect(Unit) { Usage.trim(act); while (true) { Usage.tick(act, b); Plus.checkLimit(act); kotlinx.coroutines.delay(2000) } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (Theme.topBar && !b.focusMode && !neo) Omnibox(b, t)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (neo) NeoHome(b) { sheet = it } else if (t.home) Home(b) else AndroidView({ c ->
                SwipeRefreshLayout(c).apply {
                    addView(RefreshFrame(c, { b.swipeUp && !b.tab.desktop && !b.mouse }, { b.tab.web }))
                    setColorSchemeColors(0xFF35E6FF.toInt(), 0xFFFFC247.toInt())
                    setOnChildScrollUpCallback { _, _ -> b.tab.web.scrollY > 0 }
                    setOnRefreshListener { b.tab.web.reload() }
                }
            }, Modifier.fillMaxSize()) { swipe ->
                swipe.isEnabled = !t.desktop
                if (t.progress == 100) swipe.isRefreshing = false
                val frame = (0 until swipe.childCount).map { swipe.getChildAt(it) }.filterIsInstance<FrameLayout>().first()
                if (frame.getChildAt(0) !== t.web) {
                    frame.removeAllViews()
                    (t.web.parent as? ViewGroup)?.removeView(t.web)
                    frame.addView(t.web, FrameLayout.LayoutParams(-1, -1))
                }
            }
            if (b.mouse && !t.home) Cursor(b)
            LabsOverlay(b)
            if (!b.focusMode && !neo) SmallFloatingActionButton({ Ai.open = true }, Modifier.align(Alignment.BottomEnd).padding(12.dp)) { Text("💬") }
            if (b.focusMode) FocusExit(b, Modifier.align(Alignment.TopEnd))
        }
        SplitPane(b)
        if (t.progress < 100) LinearProgressIndicator({ t.progress / 100f }, Modifier.fillMaxWidth(), color = Gold)
        if (!b.focusMode) {
        find?.let { q ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(q, { find = it; t.web.findAllAsync(it) }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Find in page") })
                Btn("▲") { t.web.findNext(false) }; Btn("▼") { t.web.findNext(true) }; Btn("✕") { t.web.clearMatches(); find = null }
            }
        }
        if (!Theme.topBar && !neo) Omnibox(b, t)
        }
        PowerBars(b)
        if (!b.focusMode) BottomBar(b, { sheet = "menu" }, { sheet = "tabs" })
    }
    if (sheet.isNotEmpty()) ModalBottomSheet({ sheet = "" }) {
        when (sheet) {
            "tabs" -> {
                Row { Btn("+ Tab") { b.newTab(); sheet = "" }; Btn("+ Incognito") { b.newTab(true); sheet = "" }; Btn("Close all") { b.closeAll(); sheet = "" } }
                var group by remember { mutableStateOf("") }
                Row { (listOf("") + GROUPS).forEach { g -> FilterChip(group == g, { group = g }, { Text(g.ifEmpty { "All" }) }, Modifier.padding(3.dp)) } }
                var find2 by remember { mutableStateOf("") }
                OutlinedTextField(find2, { find2 = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), singleLine = true, placeholder = { Text("Tabs खोजें") })
                val shown = b.tabs.indices.filter { (group.isEmpty() || b.tabs[it].group == group) &&
                    (b.tabs[it].title.contains(find2, true) || b.tabs[it].url.contains(find2, true)) }
                LazyVerticalGrid(GridCells.Fixed(2), Modifier.heightIn(max = 450.dp)) {
                    items(shown.size) { n ->
                        val i = shown[n]
                        val x = b.tabs[i]
                        Card({ b.select(i); sheet = "" }, Modifier.padding(6.dp).height(130.dp),
                            colors = CardDefaults.cardColors(if (x.incognito) lerp(Panel2, Color(0xFF9C3FB5), .3f) else Panel2)) {
                            Row { Text(if (i == b.index) "● " else "", color = Cyan); Spacer(Modifier.weight(1f)); Btn("✕") { b.close(x) } }
                            Text("🏷 " + x.group.ifEmpty { "Group" }, Modifier.clickable { x.group = GROUPS.getOrElse(GROUPS.indexOf(x.group) + 1) { "" } }.padding(horizontal = 8.dp), color = Gold, fontSize = 12.sp)
                            Text(x.title, Modifier.padding(horizontal = 8.dp), maxLines = 1)
                            Text(x.url, Modifier.padding(horizontal = 8.dp), maxLines = 2, fontSize = 11.sp, color = Muted)
                        }
                    }
                }
            }
            "menu" -> LazyVerticalGrid(GridCells.Fixed(4), Modifier.heightIn(max = 450.dp)) {
                fun row(label: String, action: () -> Unit) = item { MenuTile(label, action) }
                fun on(v: Boolean) = if (v) "  ● On" else ""
                row("Forward") { if (t.web.canGoForward()) { t.home = false; t.web.goForward() }; sheet = "" }
                row("Add shortcut") { if (!t.home) b.addShortcut(t.url); sheet = "" }
                row("Private space") { Private.enter(b); sheet = "" }
                row("Max data saver" + on(b.maxSave)) { b.toggleData("max") }
                row("AI Studio preview off" + on(b.previewOff)) { b.toggleData("preview") }
                row("Theme और layout") { sheet = "theme" }
                row("AI चैट") { Ai.open = true; sheet = "" }
                row("Tools") { sheet = "labs" }
                row("Swipe up refresh" + on(b.swipeUp)) { b.toggleSwipeUp() }
                row("Desktop site" + on(t.desktop)) { b.toggleDesktop(); sheet = "" }
                row("Ad and tracker blocker" + on(b.adBlock)) { b.toggle("ad") }
                row("No images" + on(b.noImages)) { b.toggle("img") }
                row("Ultra data saver" + on(b.saver)) { b.toggle("saver") }
                row("Dark websites" + on(b.dark)) { b.toggle("dark") }
                row("Reload") { t.web.reload(); sheet = "" }
                row("Find in page") { if (!t.home) find = ""; sheet = "" }
                row("Reader mode") { if (!t.home) b.readMode(); sheet = "" }
                for ((label, code) in listOf("Hindi" to "hi", "English" to "en"))
                    row("Translate to $label") { if (!t.home) b.open("https://translate.google.com/translate?sl=auto&tl=$code&u=" + android.net.Uri.encode(t.url)); sheet = "" }
                row("Strong password") { if (!t.home) strongPassword(b, t.web); sheet = "" }
                row("Save login") { b.vault.save(t.web); sheet = "" }
                row("Autofill login") { b.vault.fill(t.web); sheet = "" }
                row("Forget login for this site") { b.vault.forget(t.web); sheet = "" }
                row("Save page offline") { b.savePage(); sheet = "" }
                row("Offline pages") { sheet = "offline" }
                row("Set as default browser") { makeDefault(act); sheet = "" }
                row("Clear browsing data") { confirmClear(act, b); sheet = "" }
                row("App lock" + on(b.lockOn)) { b.vault.unlock { b.setLock(!b.lockOn) }; sheet = "" }
                row("Full screen") { b.focusMode = true; sheet = "" }
                row("Page zoom" + on(b.zoomBar)) { b.zoomBar = !b.zoomBar; sheet = "" }
                row("Virtual mouse" + on(b.mouse)) { b.mouse = !b.mouse; sheet = "" }
                row("PC keyboard bar" + on(b.keys)) { b.keys = !b.keys; sheet = "" }
                row("Split screen" + on(b.split != null)) { b.toggleSplit(); sheet = "" }
                row("Save as PDF") { if (!t.home) savePdf(act, t); sheet = "" }
                row("Site settings") { if (!t.home) sheet = "site" }
                row("Data report") { sheet = "data" }
                row("Backup") { sheet = "backup" }
                row("Share") {
                    act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t.url), "Share")); sheet = ""
                }
                row("Add bookmark") { b.addBookmark(); sheet = "" }
                row("Bookmarks") { sheet = "marks" }
                row("History") { sheet = "history" }
                row("Settings: search engine (${b.engine})") { sheet = "settings" }
                row("Read aloud") { if (!t.home) b.readMode(); sheet = "" }
                row("Screenshot") { if (!t.home) screenshot(act, t.web); sheet = "" }
                row("Page QR") { if (!t.home) showQr(act, t.url); sheet = "" }
                row("HTTPS only" + on(b.httpsOnly)) { b.privacy("https") }
                row("Block 3rd-party cookies" + on(b.block3p)) { b.privacy("c3p") }
                row("Reopen closed tab") { b.reopen(); sheet = "" }
                row("Custom script") { if (!t.home) editScript(b); sheet = "" }
                row("GitHub push") { sheet = "gh" }
                row("Dev tools") { Dev.open = true; sheet = "" }
                row("Add to home screen") { if (!t.home) pinSite(act, t.url, t.title); sheet = "" }
                row("Clear cache") { t.web.clearCache(true); b.toast("Cache cleared"); sheet = "" }
                row("Tab sleep" + on(b.tabSleep)) { b.performance("sleep") }
                row("Lite mode" + on(b.lite)) { b.performance("lite") }
                row("Desktop width: ${b.width}") { b.performance("width") }
                row("Landscape workspace") { b.focusMode = true; act.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE; sheet = "" }
                row("Send Ctrl+S") { if (!t.home) b.ctrlS(); sheet = "" }
                row("About") { sheet = "about" }
                row("Downloads") { sheet = "dl" }
                row("PDF reader") { pdfPick.launch(arrayOf("application/pdf")); sheet = "" }
                row("Study mode") { sheet = "study" }
                row("Home icons") { sheet = "icons" }
                row("Wallpaper") { sheet = "wall" }
                row("Data limit") { sheet = "data" }
            }
            "settings" -> Column {
                Text((if (b.autoDesk) "● " else "○ ") + "Auto desktop mode for heavy web apps", Modifier.fillMaxWidth().clickable { b.toggleAuto() }.padding(20.dp, 14.dp))
                ENGINES.keys.forEach { name ->
                    Row(Modifier.fillMaxWidth().clickable { b.chooseEngine(name); sheet = "" }.padding(20.dp, 14.dp)) {
                        Text((if (name == b.engine) "● " else "○ ") + name)
                    }
                }
            }
            "gh" -> GitHubPush { b.newTab(); b.open(it); sheet = "" }
            "dl" -> DownloadList(b.downloads)
            "theme" -> ThemeSheet()
            "labs" -> LabsSheet(b) { sheet = "" }
            "offline" -> OfflineList(b) { sheet = "" }
            "site" -> SiteSettings(b) { sheet = "" }
            "data" -> UsageSheet()
            "backup" -> Backup(b)
            "study" -> StudySheet(b)
            "icons" -> IconSheet(b)
            "wall" -> WallpaperSheet()
            "about" -> Text("Xflox Fast Browser\nVersion ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\ncom.arshfaris.xfloxbrowser\nPowered by Android System WebView", Modifier.padding(24.dp))
            else -> Pages(b, sheet == "marks") { sheet = "" }
        }
    }
}

@Composable
fun Btn(label: String, action: () -> Unit) = TextButton(action) { Text(label, fontSize = 18.sp) }

