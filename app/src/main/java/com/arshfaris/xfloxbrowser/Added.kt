package com.arshfaris.xfloxbrowser

import android.net.Uri
import android.text.Html
import android.text.TextUtils
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import java.security.SecureRandom
import org.json.JSONObject

fun showErrorPage(v: WebView, url: String, reason: String) {
    val u = TextUtils.htmlEncode(url)
    val page = "<meta name='viewport' content='width=device-width'><body style='background:#060b13;color:#eef3ff;font-family:sans-serif;text-align:center;padding:60px 24px'>" +
        "<h2>पेज नहीं खुला</h2><p>${TextUtils.htmlEncode(reason)}</p><p>इंटरनेट जाँचें। Saved pages: menu → Offline pages</p>" +
        "<a href=\"$u\" style='display:inline-block;padding:14px 32px;border-radius:24px;background:#38d9f5;color:#060b13;text-decoration:none'>दोबारा कोशिश करें</a>"
    v.loadDataWithBaseURL(url, page, "text/html", "utf-8", url)
}

@Composable
fun BookmarkTools(b: Browser) {
    val c = LocalContext.current
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val html = c.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val links = Regex("<a\\s[^>]*href=\"(https?://[^\"]+)\"", RegexOption.IGNORE_CASE).findAll(html)
                .map { Html.fromHtml(it.groupValues[1], Html.FROM_HTML_MODE_LEGACY).toString() }.distinct().toList()
            b.importLists(links, emptyList())
            b.toast("${links.size} bookmarks import हुए")
        }.onFailure { b.toast("File नहीं पढ़ी जा सकी") }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri != null) runCatching {
            val rows = b.bookmarks.joinToString("\n") { val u = TextUtils.htmlEncode(it); "<DT><A HREF=\"$u\">${TextUtils.htmlEncode(Uri.parse(it).host ?: it)}</A>" }
            c.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use {
                it.write("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n$rows\n</DL><p>\n")
            }
            b.toast("Bookmarks export हुए")
        }.onFailure { b.toast("Export failed") }
    }
    Row {
        TextButton({ import.launch(arrayOf("text/html")) }) { Text("Import") }
        TextButton({ export.launch("xflox-bookmarks.html") }) { Text("Export") }
    }
}

fun strongPassword(b: Browser, w: WebView) {
    if (Uri.parse(w.url ?: "").scheme != "https") return b.toast("Open an https login page first")
    val sets = listOf("ABCDEFGHJKLMNPQRSTUVWXYZ", "abcdefghijkmnopqrstuvwxyz", "23456789", "!@#%*?-_")
    val r = SecureRandom()
    val chars = (sets.map { it[r.nextInt(it.length)] } + List(12) { sets.joinToString("").let { it[r.nextInt(it.length)] } }).toMutableList()
    chars.shuffle(r)
    val value = JSONObject.quote(chars.joinToString(""))
    w.evaluateJavascript("(v=>{const f=[...document.querySelectorAll('input[type=password]')];const set=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;f.forEach(e=>{set.call(e,v);e.dispatchEvent(new Event('input',{bubbles:true}))});return f.length})($value)") { n ->
        b.toast(if (n == "0" || n == "null") "Password box नहीं मिला" else "Strong password भर दिया, अब Save login दबाएँ")
    }
}
