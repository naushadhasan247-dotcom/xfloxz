package com.arshfaris.xfloxbrowser

import android.content.Context
import android.net.TrafficStats
import android.net.Uri
import android.os.Process
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

fun dataSize(bytes: Long) = if (bytes >= 1_073_741_824) "%.2f GB".format(bytes / 1073741824.0) else "%.1f MB".format(bytes / 1048576.0)

// Android counts bytes for the whole app, so each new chunk is credited to the site on screen
object Usage {
    private var last = -1L
    private fun prefs(c: Context) = c.getSharedPreferences("usage", 0)

    fun tick(c: Context, b: Browser) {
        val uid = Process.myUid()
        val now = TrafficStats.getUidRxBytes(uid) + TrafficStats.getUidTxBytes(uid)
        val used = if (last < 0) 0 else (now - last).coerceAtLeast(0)
        last = now
        if (used == 0L) return
        val t = b.tab
        val site = when {
            Ai.open || t.home -> "Xflox ऐप (AI, होम)"
            t.incognito -> "Private tabs"
            else -> Uri.parse(t.url).host?.removePrefix("www.") ?: "अन्य"
        }
        val key = "${LocalDate.now()}|$site"
        val p = prefs(c)
        p.edit().putLong(key, p.getLong(key, 0) + used).apply()
    }

    private fun since(c: Context, day: String): Map<String, Long> = prefs(c).all.entries
        .filter { it.key.substringBefore('|') >= day }
        .groupBy({ it.key.substringAfter('|') }, { it.value as Long }).mapValues { it.value.sum() }

    fun today(c: Context) = since(c, LocalDate.now().toString()).values.sum()
    fun sites(c: Context, days: Long) = since(c, LocalDate.now().minusDays(days - 1).toString()).toList().sortedByDescending { it.second }
    fun clear(c: Context) = prefs(c).edit().clear().apply()

    fun trim(c: Context) {
        val old = LocalDate.now().minusDays(31).toString()
        val e = prefs(c).edit()
        prefs(c).all.keys.filter { it.substringBefore('|') < old }.forEach { e.remove(it) }
        e.apply()
    }
}

@Composable
fun UsageSheet() {
    val c = LocalContext.current
    var days by remember { mutableLongStateOf(1L) }
    val list = remember(days) { Usage.sites(c, days) }
    val total = list.sumOf { it.second }
    LazyColumn(Modifier.heightIn(max = 520.dp).padding(horizontal = 18.dp)) {
        item {
            Text("📊 डेटा खर्च", fontSize = 20.sp, color = Cyan)
            Row { listOf(1L to "आज", 7L to "7 दिन", 30L to "30 दिन").forEach { (d, n) -> Chip(n, days == d) { days = d } } }
            Text(dataSize(total), fontSize = 34.sp, color = Gold)
            Text("रोज़ की लिमिट (पहुँचने पर चेतावनी)", fontSize = 13.sp)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                listOf(0 to "Off", 200 to "200 MB", 500 to "500 MB", 1024 to "1 GB", 2048 to "2 GB").forEach { (mb, n) ->
                    Chip(n, Plus.limitMb == mb) { Plus.limitMb = mb; Plus.prefs(c).edit().putInt("limit", mb).apply() }
                }
            }
            Text("वेबसाइट-वार आँकड़े अनुमान हैं: जो site स्क्रीन पर होती है, डेटा उसी में गिना जाता है।", fontSize = 11.sp, color = Muted)
        }
        items(list) { (site, bytes) ->
            Column(Modifier.padding(vertical = 8.dp)) {
                Row { Text(site, Modifier.weight(1f), maxLines = 1); Text(dataSize(bytes), color = Cyan) }
                LinearProgressIndicator({ if (total > 0) bytes.toFloat() / total else 0f }, Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
        if (list.isEmpty()) item { Text("अभी कोई डेटा दर्ज नहीं", Modifier.padding(20.dp)) }
    }
}
