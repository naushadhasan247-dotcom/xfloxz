package com.arshfaris.xfloxbrowser

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

private val HEAVY_FILES = listOf(".mp4", ".webm", ".m3u8", ".m4s", ".ts", ".mp3", ".m4a", ".ogg", ".mov",
    ".woff", ".woff2", ".ttf", ".otf")

private fun empty(type: String = "text/plain", body: String = "") =
    WebResourceResponse(type, "utf-8", ByteArrayInputStream(body.toByteArray()))

private fun under(host: String, domain: String) = host == domain || host.endsWith(".$domain")

// Returns a blank reply for things that must not be downloaded, or null to let them through
fun dataGuard(r: WebResourceRequest, page: String, previewOff: Boolean, maxSave: Boolean): WebResourceResponse? {
    if (r.isForMainFrame) return null
    val host = r.url.host ?: return null
    val pageHost = Uri.parse(page).host ?: ""
    // AI Studio runs the app preview in a frame on these two kinds of address
    if (previewOff && (under(pageHost, "aistudio.google.com") || under(pageHost, "ai.studio")) &&
        (under(host, "scf.usercontent.goog") || (under(host, "run.app") && (host.startsWith("ais-dev-") || host.startsWith("ais-pre-"))))) {
        return empty("text/html", "<body style='background:#111;color:#aaa;font:15px sans-serif;text-align:center;padding-top:35%'>" +
            "प्रीव्यू बंद है (डेटा बचाने के लिए)<br><br>चालू करने के लिए: ⋮ → AI Studio preview off</body>")
    }
    if (!maxSave) return null
    val path = r.url.path?.lowercase() ?: ""
    val heavy = HEAVY_FILES.any { path.endsWith(it) } || under(host, "googlevideo.com") ||
        under(host, "fonts.gstatic.com") || under(host, "fonts.googleapis.com")
    return if (heavy) empty() else null
}
