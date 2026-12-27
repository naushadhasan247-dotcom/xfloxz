package com.arshfaris.xfloxbrowser

import android.Manifest
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import android.webkit.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.util.UUID

val HEAVY = listOf("aistudio.google.com", "github.dev", "app.github.dev", "vscode.dev", "canva.com", "studio.youtube.com",
    "figma.com", "codesandbox.io", "stackblitz.com", "replit.com", "bolt.new", "lovable.dev", "colab.research.google.com",
    "console.firebase.google.com", "console.cloud.google.com", "docs.google.com", "drive.google.com", "supabase.com",
    "vercel.com", "photopea.com")

private const val SPOOF = """(()=>{
Object.defineProperty(Navigator.prototype,'platform',{get:()=>'Win32'});
if(window!==top)return;
const want='width=1280, minimum-scale=0.1, maximum-scale=5, user-scalable=yes';
const fix=()=>{const m=document.querySelectorAll('meta[name=viewport]');m.forEach(e=>{if(e.content!==want)e.content=want});
if(!m.length&&document.head){const e=document.createElement('meta');e.name='viewport';e.content=want;document.head.appendChild(e)}};
new MutationObserver(fix).observe(document,{childList:true,subtree:true,attributes:true,attributeFilter:['content']});
})()"""

var deskWidth = 1280

private var mobileHints: UserAgentMetadata? = null

fun desktopMode(t: Tab) {
    val s = t.web.settings
    val hints = WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)
    if (hints && mobileHints == null) mobileHints = WebSettingsCompat.getUserAgentMetadata(s)
    val v = Regex("""Chrome/(\d+)""").find(android.webkit.WebSettings.getDefaultUserAgent(t.web.context))?.groupValues?.get(1) ?: "131"
    s.userAgentString = if (t.desktop) DESKTOP_UA.replace("131", v) else null
    if (hints) {
        val windows = UserAgentMetadata.Builder()
            .setBrandVersionList(listOf("Google Chrome", "Chromium").map {
                UserAgentMetadata.BrandVersion.Builder().setBrand(it).setMajorVersion(v).setFullVersion("$v.0.0.0").build()
            })
            .setFullVersion("$v.0.0.0").setPlatform("Windows").setPlatformVersion("10.0.0")
            .setArchitecture("x86").setBitness(64).setModel("").setMobile(false).build()
        (if (t.desktop) windows else mobileHints)?.let { WebSettingsCompat.setUserAgentMetadata(s, it) }
    }
    if (!t.desktop) { t.script?.remove(); t.script = null }
    else if (t.script == null && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
        t.script = WebViewCompat.addDocumentStartJavaScript(t.web, SPOOF.replace("width=1280", "width=$deskWidth"), setOf("*"))
}

// createIntent() can't handle ".zip"-style filters, so only real MIME types are passed on
fun chooser(p: WebChromeClient.FileChooserParams): Intent {
    val types = p.acceptTypes.filter { it.isNotBlank() }
    val i = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)
    if (types.isNotEmpty() && types.all { '/' in it }) i.putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
    return i
}

class WebExtras(private val act: ComponentActivity) {
    private var pending: PermissionRequest? = null
    private val tokens = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val needs = mapOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE to Manifest.permission.RECORD_AUDIO,
        PermissionRequest.RESOURCE_VIDEO_CAPTURE to Manifest.permission.CAMERA)

    private val launcher = act.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got ->
        pending?.let { r ->
            val ok = r.resources.filter { got[needs[it]] == true }
            if (ok.isEmpty()) r.deny() else r.grant(ok.toTypedArray())
        }
        pending = null
    }

    fun ask(r: PermissionRequest) {
        val wanted = r.resources.mapNotNull { needs[it] }
        if (wanted.isEmpty() || pending != null) return r.deny()
        pending = r
        AlertDialog.Builder(act).setTitle(r.origin.host)
            .setMessage("Allow this site to use your " + wanted.joinToString(" and ") { if (it == Manifest.permission.CAMERA) "camera" else "microphone" } + "?")
            .setPositiveButton("Allow") { _, _ -> launcher.launch(wanted.toTypedArray()) }
            .setNegativeButton("Block") { _, _ -> r.deny(); pending = null }
            .setOnCancelListener { r.deny(); pending = null }
            .show()
    }

    private var geo: Pair<String, android.webkit.GeolocationPermissions.Callback>? = null
    private val geoLauncher = act.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got ->
        geo?.let { (o, cb) -> cb.invoke(o, got.values.any { it }, false) }; geo = null
    }
    fun location(origin: String, cb: android.webkit.GeolocationPermissions.Callback) {
        if (geo != null) return cb.invoke(origin, false, false)
        AlertDialog.Builder(act).setMessage("Allow $origin to use your location?")
            .setPositiveButton("Allow") { _, _ -> geo = origin to cb; geoLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
            .setNegativeButton("Block") { _, _ -> cb.invoke(origin, false, false) }
            .setOnCancelListener { cb.invoke(origin, false, false) }.show()
    }

    fun prepare(web: WebView) {
        web.addJavascriptInterface(this, "XfBlob")
        // Keep blob links alive long enough to be read
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
            WebViewCompat.addDocumentStartJavaScript(web, "(()=>{const r=URL.revokeObjectURL;URL.revokeObjectURL=u=>setTimeout(()=>r.call(URL,u),10000)})()", setOf("*"))
    }

    fun saveLocal(web: WebView, url: String, mime: String?) {
        if (url.startsWith("data:")) return write(url, mime)
        if (!url.startsWith("blob:")) return say("This download type isn't supported")
        val token = UUID.randomUUID().toString()
        tokens[token] = mime ?: ""
        val q = org.json.JSONObject.quote(url)
        web.evaluateJavascript("fetch($q).then(r=>r.blob()).then(b=>{if(b.size>50e6)throw 0;const f=new FileReader();f.onload=()=>XfBlob.save('$token',f.result);f.readAsDataURL(b)}).catch(()=>XfBlob.save('$token',''))", null)
    }

    // One-time token: a page can't write files unless a download was started
    @JavascriptInterface
    fun save(token: String, data: String) {
        val mime = tokens.remove(token) ?: return
        act.runOnUiThread { if (data.isEmpty()) say("Couldn't read this file (or it is over 50 MB)") else write(data, mime) }
    }

    private fun write(dataUrl: String, mime: String?) {
        runCatching {
            val head = dataUrl.substringBefore(',')
            val body = dataUrl.substringAfter(',')
            val type = mime?.takeIf { it.isNotBlank() } ?: head.removePrefix("data:").substringBefore(';')
            val bytes = if (head.endsWith(";base64")) Base64.decode(body, Base64.DEFAULT) else Uri.decode(body).toByteArray()
            val zip = bytes.size > 3 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() && "zip" in type
            val name = "xflox-${System.currentTimeMillis()}." + (if (zip) "zip" else MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "bin")
            val values = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, type) }
            val uri = act.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
            act.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
            say("Saved $name to phone Downloads")
            if (zip) AlertDialog.Builder(act).setMessage("Push this ZIP to GitHub?")
                .setPositiveButton("Push to GitHub") { _, _ -> GhOpen.zip = uri }.setNegativeButton("Later", null).show()
        }.onFailure { say("Download failed") }
    }

    private fun say(s: String) = Toast.makeText(act, s, Toast.LENGTH_LONG).show()
}
