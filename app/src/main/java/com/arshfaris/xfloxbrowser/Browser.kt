package com.arshfaris.xfloxbrowser

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.webkit.*
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
private val ADS = listOf("doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
    "googletagmanager.com", "adservice.google.com", "adnxs.com", "amazon-adsystem.com", "taboola.com", "outbrain.com",
    "criteo.com", "scorecardresearch.com", "hotjar.com", "mixpanel.com", "connect.facebook.net", "rubiconproject.com",
    "pubmatic.com", "adsafeprotected.com", "moatads.com", "quantserve.com", "clarity.ms")

val ENGINES = mapOf("Google" to "https://www.google.com/search?q=", "DuckDuckGo" to "https://duckduckgo.com/?q=",
    "Bing" to "https://www.bing.com/search?q=", "Brave" to "https://search.brave.com/search?q=")
private val HOST = Regex("""(localhost|(\d{1,3}\.){3}\d{1,3}|([\p{L}\p{M}\p{N}-]+\.)+(\p{L}{2,}|xn--[a-z0-9-]+))(:\d+)?([/?#]\S*)?""", RegexOption.IGNORE_CASE)
fun asUrl(s: String): String? = when {
    s.startsWith("http://", true) || s.startsWith("https://", true) -> s
    HOST.matches(s) -> "https://$s"
    else -> null
}

class Tab(val web: WebView, val incognito: Boolean) {
    var url by mutableStateOf("")
    var title by mutableStateOf("New tab")
    var home by mutableStateOf(true)
    var resumed = false
    var auto = false
    var group by mutableStateOf("")
    var pending = ""
    var script: ScriptHandler? = null
    var progress by mutableIntStateOf(100)
    var desktop by mutableStateOf(false)
}

class Browser(val act: ComponentActivity) {
    val prefs = act.getSharedPreferences("neon", Context.MODE_PRIVATE)
    val downloads = Downloads.get(act)
    var httpsOnly by mutableStateOf(act.getSharedPreferences("neon", 0).getBoolean("https", false))
    var block3p by mutableStateOf(act.getSharedPreferences("neon", 0).getBoolean("c3p", false))
    val closed = mutableListOf<String>()
    val vault = Vault(act)
    val site = act.getSharedPreferences("site", 0)
    fun importLists(marks: List<String>, dial: List<String>) {
        bookmarks = (bookmarks + marks).distinct(); save("marks", bookmarks)
        shortcuts = (shortcuts + dial).distinct(); save("dial", shortcuts)
    }
    fun flip(key: String, on: Boolean) {
        site.edit().putBoolean(key, on).apply()
        auto(tab, tab.url); tab.web.reload()
    }
    var focusMode by mutableStateOf(false)
    var previewOff by mutableStateOf(act.getSharedPreferences("neon", 0).getBoolean("noPreview", true))
    var maxSave by mutableStateOf(act.getSharedPreferences("neon", 0).getBoolean("max", false))
    fun toggleData(key: String) {
        if (key == "max") maxSave = !maxSave else previewOff = !previewOff
        prefs.edit().putBoolean("max", maxSave).putBoolean("noPreview", previewOff).apply()
        tabs.forEach { apply(it) }
        Ai.live?.settings?.blockNetworkImage = maxSave
        if (!tab.home) tab.web.reload()
    }
    var swipeUp by mutableStateOf(act.getSharedPreferences("neon", 0).getBoolean("swipeUp", true))
    fun toggleSwipeUp() { swipeUp = !swipeUp; prefs.edit().putBoolean("swipeUp", swipeUp).apply() }
    var tabSleep by mutableStateOf(act.getSharedPreferences("neon", 0).getBoolean("sleep", false))
    var lite by mutableStateOf(act.getSharedPreferences("neon", 0).getBoolean("lite", false))
    var width by mutableIntStateOf(act.getSharedPreferences("neon", 0).getInt("width", 1280).also { deskWidth = it })
    fun performance(key: String) {
        when (key) {
            "sleep" -> tabSleep = !tabSleep
            "lite" -> { lite = !lite; tab.web.reload() }
            else -> {
                width = when (width) { 1024 -> 1280; 1280 -> 1600; else -> 1024 }; deskWidth = width
                tabs.forEach { it.script?.remove(); it.script = null; desktopMode(it) }
                if (tab.desktop) tab.web.reload()
            }
        }
        prefs.edit().putBoolean("sleep", tabSleep).putBoolean("lite", lite).putInt("width", width).apply()
    }
    // Unload older background tabs; the current and previous ones stay alive (login popups need their opener)
    private fun nap(previous: Tab) {
        if (!tabSleep) return
        tabs.forEach {
            if (it !== tab && it !== previous && it !== split && !it.incognito && it.pending.isEmpty() && it.url.startsWith("http")) {
                it.pending = it.url; it.web.loadUrl("about:blank")
            }
        }
    }
    fun ctrlS() {
        val now = android.os.SystemClock.uptimeMillis()
        listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP).forEach {
            tab.web.dispatchKeyEvent(android.view.KeyEvent(now, now, it, android.view.KeyEvent.KEYCODE_S, 0,
                android.view.KeyEvent.META_CTRL_ON or android.view.KeyEvent.META_CTRL_LEFT_ON))
        }
    }
    var mouse by mutableStateOf(false)
    var keys by mutableStateOf(false)
    var zoomBar by mutableStateOf(false)
    var split by mutableStateOf<Tab?>(null)
    var cx by mutableFloatStateOf(200f)
    var cy by mutableFloatStateOf(200f)
    private val ads = AdList(act)
    var lockOn by mutableStateOf(act.getSharedPreferences("neon", 0).getBoolean("lock", false))
    var locked by mutableStateOf(lockOn)
    fun setLock(on: Boolean) { lockOn = on; prefs.edit().putBoolean("lock", on).apply() }
    fun saveTabs() {
        val keep = tabs.filter { !it.incognito && !it.home && it.url.startsWith("http") }
        save("tabs", keep.map { it.url })
        save("groups", keep.map { it.group.ifEmpty { "-" } })
        prefs.edit().putInt("tabAt", keep.indexOf(tab)).apply()
    }
    private fun restore() {
        val saved = load("tabs")
        if (saved.isEmpty()) return
        saved.forEachIndexed { n, u -> if (n > 0) newTab(); tab.url = u; tab.title = u; tab.home = false; tab.pending = u }
        load("groups").forEachIndexed { n, g -> tabs.getOrNull(n)?.group = g.takeIf { it != "-" } ?: "" }
        select(prefs.getInt("tabAt", 0).coerceIn(0, tabs.lastIndex))
    }
    // A restored tab loads only when it is first shown, to save data
    private fun wake() {
        val u = tab.pending
        if (u.isEmpty()) return
        tab.pending = ""; auto(tab, u); tab.web.loadUrl(u)
    }
    private val extras = WebExtras(act)
    var autoDesk by mutableStateOf(act.getSharedPreferences("neon", 0).getBoolean("auto", true))
    private var lastCrash = ""
    fun toggleAuto() { autoDesk = !autoDesk; prefs.edit().putBoolean("auto", autoDesk).apply() }
    private fun auto(t: Tab, url: String): Boolean {
        val h = Uri.parse(url).host ?: return false
        t.web.settings.javaScriptEnabled = !site.getBoolean("j:$h", false)
        val forced = if (site.contains("d:$h")) site.getBoolean("d:$h", false) else null
        val heavy = forced ?: (autoDesk && HEAVY.any { h == it || h.endsWith(".$it") })
        if (heavy == t.desktop || (!heavy && !t.auto && forced == null)) return false
        t.desktop = heavy; t.auto = heavy; apply(t)
        return true
    }
    var reader by mutableStateOf<List<String>?>(null)
    val tabs = mutableStateListOf<Tab>()
    var index by mutableIntStateOf(0)
    val tab get() = tabs[index]
    var adBlock by mutableStateOf(prefs.getBoolean("ad", true))
    var noImages by mutableStateOf(prefs.getBoolean("img", false))
    var saver by mutableStateOf(prefs.getBoolean("saver", false))
    var dark by mutableStateOf(prefs.getBoolean("dark", false))
    private val blocked = AtomicInteger(prefs.getInt("blocked", 0))
    var blockedCount by mutableIntStateOf(blocked.get())
    var bookmarks by mutableStateOf(load("marks"))
    var history by mutableStateOf(load("hist"))
    var fullscreen by mutableStateOf<View?>(null)
    private var fullscreenDone: WebChromeClient.CustomViewCallback? = null
    private var files: ValueCallback<Array<Uri>>? = null
    private val multi = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    private val incogName = "incog-${System.currentTimeMillis()}"

    private val picker = act.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        val clip = data?.clipData
        val uris = if (r.resultCode != android.app.Activity.RESULT_OK) null
            else if (clip != null) Array(clip.itemCount) { clip.getItemAt(it).uri }
            else data?.data?.let { arrayOf(it) }
        files?.onReceiveValue(uris); files = null
    }

    init {
        if (multi) ProfileStore.getInstance().let { s ->
            s.allProfileNames.filter { it.startsWith("incog-") }.forEach { runCatching { s.deleteProfile(it) } }
        }
        newTab()
        restore()
    }

    private fun load(k: String) = prefs.getString(k, "")!!.lines().filter { it.isNotBlank() }
    private fun save(k: String, v: List<String>) = prefs.edit().putString(k, v.joinToString("\n")).apply()
    fun toast(s: String) = Toast.makeText(act, s, Toast.LENGTH_SHORT).show()
    fun addBookmark() { if (tab.url.isNotEmpty()) { bookmarks = (listOf(tab.url) + bookmarks).distinct(); save("marks", bookmarks); toast("Bookmarked") } }
    fun removeBookmark(u: String) { bookmarks = bookmarks - u; save("marks", bookmarks) }
    fun clearHistory() { history = emptyList(); save("hist", history); clearMeta(act, bookmarks) }

    var shortcuts by mutableStateOf(load("dial"))
    var xflox by mutableStateOf(prefs.getString("xflox", "")!!)
    private fun link(s: String) = s.trim().takeIf { '.' in it && ' ' !in it }?.let { if ("://" in it) it else "https://$it" }
    fun addShortcut(s: String) { link(s)?.let { shortcuts = (shortcuts + it).distinct(); save("dial", shortcuts) } ?: toast("Enter a web address") }
    fun removeShortcut(u: String) { shortcuts = shortcuts - u; save("dial", shortcuts) }
    fun saveXflox(s: String) { link(s)?.let { xflox = it; prefs.edit().putString("xflox", it).apply() } ?: toast("Enter a web address") }
    fun resume(url: String) {
        if (tab.url.isNotEmpty()) { tab.home = false; return }
        tab.resumed = true
        tab.web.settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
        open(url)
    }

    var engine by mutableStateOf(prefs.getString("engine", "Google")!!.takeIf { it in ENGINES } ?: "Google")
        private set
    fun chooseEngine(name: String) { engine = name; prefs.edit().putString("engine", name).apply() }

    fun open(input: String) {
        val s = input.trim()
        if (s.isEmpty()) return
        val typed = asUrl(s) ?: (ENGINES.getValue(engine) + Uri.encode(s))
        tab.home = false
        tab.pending = ""
        val url = if (httpsOnly) secure(typed) else typed
        auto(tab, url)
        tab.web.loadUrl(url)
    }

    fun newTab(incognito: Boolean = false) {
        if (incognito && !multi) return toast("Update Android System WebView to use Incognito")
        val t = create(incognito)
        val previous = if (tabs.isNotEmpty()) tab else null
        previous?.web?.onPause()
        tabs.add(t); index = tabs.lastIndex
        previous?.let { nap(it) }
    }

    fun select(i: Int) { if (tabs[i] === split) split = null; val previous = tab; previous.web.onPause(); index = i; tab.web.onResume(); wake(); nap(previous) }

    fun close(t: Tab) {
        val i = tabs.indexOf(t)
        if (i < 0) return
        val current = tab
        if (!t.incognito && t.url.startsWith("http")) closed.add(t.url)
        tabs.removeAt(i)
        if (split === t) split = null
        (t.web.parent as? ViewGroup)?.removeView(t.web)
        if (t.incognito && tabs.none { it.incognito }) {
            val p = WebViewCompat.getProfile(t.web)
            p.cookieManager.removeAllCookies(null); p.webStorage.deleteAllData(); t.web.clearCache(true)
        }
        t.web.destroy()
        if (tabs.isEmpty()) { tabs.add(create(false)); index = 0 }
        else index = if (current === t) i.coerceAtMost(tabs.lastIndex) else tabs.indexOf(current)
        tab.web.onResume()
        wake()
    }

    fun closeAll() { tabs.forEach { it.pending = "" }; tabs.toList().forEach { close(it) } }

    fun apply(t: Tab): Unit = with(t.web.settings) {
        loadsImagesAutomatically = !(noImages || saver || maxSave)
        blockNetworkImage = noImages || saver || maxSave
        desktopMode(t)
        cacheMode = if (t.incognito) WebSettings.LOAD_NO_CACHE else if ((saver || maxSave) && !t.desktop) WebSettings.LOAD_CACHE_ELSE_NETWORK else WebSettings.LOAD_DEFAULT
        mediaPlaybackRequiresUserGesture = true
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING))
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(this, dark)
    }

    fun toggle(key: String) {
        when (key) { "ad" -> adBlock = !adBlock; "img" -> noImages = !noImages; "saver" -> saver = !saver; "dark" -> dark = !dark }
        prefs.edit().putBoolean("ad", adBlock).putBoolean("img", noImages).putBoolean("saver", saver).putBoolean("dark", dark).apply()
        tabs.forEach { apply(it) }
    }

    fun toggleDesktop() { tab.auto = false; tab.desktop = !tab.desktop; apply(tab); tab.web.reload() }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(incognito: Boolean): Tab {
        val web = WebView(act)
        if (incognito) WebViewCompat.setProfile(web, incogName) // must be the first call
        val t = Tab(web, incognito)
        val cookies = if (incognito) WebViewCompat.getProfile(web).cookieManager else CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(web, !block3p)
        web.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true
            useWideViewPort = true; loadWithOverviewMode = true
            builtInZoomControls = true; displayZoomControls = false
            setSupportMultipleWindows(true)
            allowFileAccess = false
        }
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        @Suppress("DEPRECATION")
        web.settings.databaseEnabled = true
        extras.prepare(web)
        web.setOnLongClickListener { longPress(act, web) }
        apply(t)
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                if (r.isForMainFrame && Plus.blocked(r.url.toString())) return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(Plus.BLOCK_PAGE.toByteArray()))
                dataGuard(r, t.url, previewOff, maxSave)?.let { return it }
                val h = r.url.host ?: return null
                if (!(adBlock || maxSave) || r.isForMainFrame || site.getBoolean("a:${Uri.parse(t.url).host}", false) || (ADS.none { h == it || h.endsWith(".$it") } && !ads.has(h))) return null
                val n = blocked.incrementAndGet()
                v.post { blockedCount = n; prefs.edit().putInt("blocked", n).apply() }
                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            }
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                if (httpsOnly && r.isForMainFrame && r.method == "GET" && r.url.scheme == "http") {
                    val s = secure(r.url.toString())
                    if (s != r.url.toString()) { v.loadUrl(s); return true }
                }
                if (r.url.scheme in listOf("http", "https") && r.isForMainFrame && r.method == "GET" && auto(t, r.url.toString())) { v.loadUrl(r.url.toString()); return true }
                if (r.url.scheme in listOf("http", "https", "about", "blob", "data")) return false
                if (r.hasGesture()) runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, r.url)) }
                return true
            }
            override fun onPageStarted(v: WebView, url: String, icon: Bitmap?) { if (url == "about:blank" && t.pending.isNotEmpty()) return; t.url = url; if (url.startsWith("http")) { v.settings.javaScriptEnabled = !site.getBoolean("j:${Uri.parse(url).host}", false); v.settings.allowFileAccess = false } }
            override fun onPageFinished(v: WebView, url: String) {
                if (url == "about:blank" && t.pending.isNotEmpty()) return
                applyZoom(v)
                if (!t.desktop) v.evaluateJavascript("(()=>{const m=document.querySelector('meta[name=viewport]');if(m)m.content=m.content.replace(/user-scalable\\s*=\\s*[^,;]+/i,'user-scalable=yes').replace(/maximum-scale\\s*=\\s*[^,;]+/i,'maximum-scale=5')})()", null)
                if (lite) v.evaluateJavascript("(()=>{const s=document.createElement('style');s.textContent='*{animation:none!important;transition:none!important;scroll-behavior:auto!important}';document.head.appendChild(s)})()", null)
                if (v.settings.javaScriptEnabled) site.getString("s:${Uri.parse(url).host}", null)?.let { v.evaluateJavascript("(()=>{$it\n})()", null) }
                if (t.resumed) { t.resumed = false; apply(t) }
                if (t.desktop) v.evaluateJavascript("document.querySelector('meta[name=viewport]')?.setAttribute('content','width=$deskWidth')", null)
            }
            override fun doUpdateVisitedHistory(v: WebView, url: String, reload: Boolean) {
                if (url == "about:blank" && t.pending.isNotEmpty()) return
                Plus.stopIfBlocked(v, url)
                t.url = url
                if (!incognito && !reload && url.startsWith("http")) { history = (listOf(url) + history).distinct().take(200); save("hist", history); logVisit(act, url, null) }
            }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: android.webkit.WebResourceError) {
                if (r.isForMainFrame && r.method == "GET" && r.url.scheme in listOf("http", "https")) showErrorPage(v, r.url.toString(), e.description.toString())
            }
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
                v.post {
                    val u = t.url; val current = tab; val desk = t.desktop; val inc = t.incognito
                    close(t)
                    if (u.isNotEmpty() && u != lastCrash) {
                        lastCrash = u; newTab(inc); tab.desktop = desk; apply(tab); open(u)
                        if (current !== t) select(tabs.indexOf(current))
                    } else toast("Tab closed: not enough memory")
                }
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView, p: Int) { t.progress = p }
            override fun onReceivedTitle(v: WebView, s: String?) { if (t.pending.isNotEmpty()) return; t.title = s ?: t.url; if (!incognito) logVisit(act, t.url, s) }
            override fun onCreateWindow(v: WebView, dialog: Boolean, gesture: Boolean, msg: Message): Boolean {
                if (!gesture) return false
                newTab(incognito); tab.desktop = t.desktop; apply(tab)
                tab.home = false
                (msg.obj as WebView.WebViewTransport).webView = tab.web
                msg.sendToTarget()
                return true
            }
            override fun onCloseWindow(w: WebView) { w.post { close(t) } }
            override fun onGeolocationPermissionsShowPrompt(origin: String, cb: GeolocationPermissions.Callback) { extras.location(origin, cb) }
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                if (!incognito) { Dev.console.add(0, "${m.messageLevel()}: ${m.message()}"); if (Dev.console.size > 200) Dev.console.removeAt(Dev.console.lastIndex) }
                return false
            }
            override fun onPermissionRequest(r: PermissionRequest) { extras.ask(r) }
            override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                files?.onReceiveValue(null); files = cb
                val i = chooser(p)
                return runCatching { picker.launch(i) }.map { true }.getOrElse { files = null; false }
            }
            override fun onShowCustomView(view: View, cb: CustomViewCallback) {
                fullscreen = view; fullscreenDone = cb
                (act.window.decorView as FrameLayout).addView(view, FrameLayout.LayoutParams(-1, -1))
            }
            override fun onHideCustomView() {
                fullscreen?.let { (act.window.decorView as FrameLayout).removeView(it) }
                fullscreen = null
            }
        }
        web.setDownloadListener { url, ua, disposition, mime, _ ->
            if (!url.startsWith("http")) extras.saveLocal(web, url, mime) else {
                val name = URLUtil.guessFileName(url, disposition, mime)
                downloads.start(name, url, ua, cookies, incognito)
                toast("Downloading $name (see menu, Downloads)")
            }
        }
        return t
    }

    fun exitFullscreen() { fullscreenDone?.onCustomViewHidden(); tab.web.webChromeClient?.onHideCustomView() }
}
