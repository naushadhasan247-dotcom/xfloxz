package com.arshfaris.xfloxbrowser

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.concurrent.thread

private fun key(): SecretKey {
    val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (ks.getKey("gh", null) as? SecretKey)?.let { return it }
    return KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder("gh", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        generateKey()
    }
}

fun store(c: Context, token: String, slot: String = "t") {
    val x = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
    c.getSharedPreferences("gh", 0).edit().putString(slot, Base64.encodeToString(x.iv + x.doFinal(token.toByteArray()), Base64.NO_WRAP)).apply()
}

fun token(c: Context, slot: String = "t"): String = runCatching {
    val b = Base64.decode(c.getSharedPreferences("gh", 0).getString(slot, "")!!, Base64.NO_WRAP)
    val x = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)) }
    String(x.doFinal(b, 12, b.size - 12))
}.getOrDefault("")

fun api(t: String, path: String, method: String = "GET", body: JSONObject? = null): String {
    val c = URL("https://api.github.com/$path").openConnection() as HttpURLConnection
    c.requestMethod = method; c.connectTimeout = 15000; c.readTimeout = 30000
    c.setRequestProperty("Authorization", "Bearer $t")
    c.setRequestProperty("Accept", "application/vnd.github+json")
    if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toString().toByteArray()) } }
    if (c.responseCode !in 200..299) error("GitHub ${c.responseCode}: " + c.errorStream?.bufferedReader()?.readText()?.take(200))
    return c.inputStream.bufferedReader().use { it.readText() }
}

fun readZip(c: Context, uri: Uri): Map<String, ByteArray> {
    val out = linkedMapOf<String, ByteArray>()
    var total = 0
    ZipInputStream(c.contentResolver.openInputStream(uri)!!).use { z ->
        while (true) {
            val e = z.nextEntry ?: break
            val parts = e.name.split('/')
            val n = parts.last()
            // Secrets and build output are never pushed
            if (e.isDirectory || parts.any { it == ".git" || it == "node_modules" || it == "build" || it == ".." } ||
                (n.startsWith(".env") && n != ".env.example") || n == "local.properties" || n.endsWith(".jks") || n.endsWith(".keystore")) continue
            val data = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16384)
            while (true) {
                val r = z.read(buf); if (r < 0) break
                total += r; if (total > 30_000_000) error("Zip is over 30 MB")
                data.write(buf, 0, r)
            }
            out[e.name] = data.toByteArray()
            if (out.size > 500) error("Over 500 files")
        }
    }
    val top = out.keys.firstOrNull()?.substringBefore('/', "") ?: ""
    return if (top.isNotEmpty() && out.keys.all { it.startsWith("$top/") }) out.mapKeys { it.key.removePrefix("$top/") } else out
}

object GhOpen { var zip by mutableStateOf<Uri?>(null) }

private fun saveRepoZip(c: Context, t: String, repo: String, branch: String) {
    val x = URL("https://api.github.com/repos/$repo/zipball/$branch").openConnection() as HttpURLConnection
    x.setRequestProperty("Authorization", "Bearer $t"); x.connectTimeout = 15000; x.readTimeout = 30000
    if (x.responseCode != 200) error("GitHub ${x.responseCode}")
    val v = android.content.ContentValues().apply {
        put(android.provider.MediaStore.Downloads.DISPLAY_NAME, repo.substringAfter('/') + ".zip")
        put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/zip")
    }
    val uri = c.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
    try { x.inputStream.use { i -> c.contentResolver.openOutputStream(uri)!!.use { i.copyTo(it) } } }
    catch (e: Exception) { c.contentResolver.delete(uri, null, null); throw e }
}

object Push {
    var link by mutableStateOf("")
    var status by mutableStateOf("")
    var busy by mutableStateOf(false)
    fun run(job: () -> Unit) {
        if (busy) return
        busy = true; status = "Working…"
        thread { try { job() } catch (e: Exception) { status = "Failed: ${e.message}" } finally { busy = false } }
    }
}

@Composable
fun GitHubPush(open: (String) -> Unit) {
    val c = LocalContext.current
    var t by remember { mutableStateOf(token(c)) }
    var input by remember { mutableStateOf("") }
    var repos by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    var repo by remember { mutableStateOf(c.getSharedPreferences("gh", 0).getString("last", null)?.split('|')?.let { it[0] to it[1] }) }
    var files by remember { mutableStateOf(mapOf<String, ByteArray>()) }
    var q by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("Update from AI Studio") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Push.run { files = readZip(c, uri); Push.status = "${files.size} files ready" }
    }
    LaunchedEffect(GhOpen.zip) {
        val uri = GhOpen.zip ?: return@LaunchedEffect
        Push.run { files = readZip(c, uri); Push.status = "${files.size} files ready. Choose a repo" }
        GhOpen.zip = null
    }
    fun load() = Push.run {
        val all = mutableListOf<Pair<String, String>>()
        for (page in 1..5) {
            val a = JSONArray(api(t, "user/repos?per_page=100&sort=updated&page=$page"))
            for (i in 0 until a.length()) a.getJSONObject(i).let { all.add(it.getString("full_name") to it.getString("default_branch")) }
            if (a.length() < 100) break
        }
        repos = all; Push.status = "Choose a repository"
    }
    fun push(name: String, branch: String) = Push.run {
        val base = "repos/$name/git"
        val head = JSONObject(api(t, "$base/ref/heads/$branch")).getJSONObject("object").getString("sha")
        val oldTree = JSONObject(api(t, "$base/commits/$head")).getJSONObject("tree").getString("sha")
        val tree = JSONArray()
        files.entries.forEachIndexed { n, (path, data) ->
            Push.status = "Uploading ${n + 1}/${files.size}"
            val sha = JSONObject(api(t, "$base/blobs", "POST", JSONObject().put("encoding", "base64")
                .put("content", Base64.encodeToString(data, Base64.NO_WRAP)))).getString("sha")
            tree.put(JSONObject().put("path", path).put("mode", if (path.endsWith("gradlew")) "100755" else "100644").put("type", "blob").put("sha", sha))
        }
        val newTree = JSONObject(api(t, "$base/trees", "POST", JSONObject().put("base_tree", oldTree).put("tree", tree))).getString("sha")
        val commit = JSONObject(api(t, "$base/commits", "POST", JSONObject().put("message", msg).put("tree", newTree)
            .put("parents", JSONArray().put(head)))).getString("sha")
        api(t, "$base/refs/heads/$branch", "PATCH", JSONObject().put("sha", commit))
        files = emptyMap(); Push.link = "https://github.com/$name/commit/$commit"; Push.status = "Pushed to $name ($branch) ✓"
    }
    Column(Modifier.padding(16.dp).heightIn(max = 520.dp)) {
        Text(Push.status)
        if (Push.link.isNotEmpty()) Btn("View commit on GitHub") { open(Push.link) }
        if (t.isEmpty()) {
            Text("Paste a GitHub token with repo access (GitHub → Settings → Developer settings → Tokens).")
            OutlinedTextField(input, { input = it }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            Btn("Save token") { if (input.isNotBlank()) { store(c, input.trim()); t = input.trim() } }
        } else {
            Row { Btn("My repos") { load() }; Btn("Forget token") { c.getSharedPreferences("gh", 0).edit().clear().apply(); t = ""; repos = emptyList() } }
            val r = repo
            if (r == null) {
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search repo") })
                LazyColumn { items(repos.filter { it.first.contains(q, true) }) { Text(it.first, Modifier.fillMaxWidth().clickable { repo = it; c.getSharedPreferences("gh", 0).edit().putString("last", "${it.first}|${it.second}").apply() }.padding(12.dp)) } }
            } else {
                Btn("${r.first} (${r.second}) ✎") { repo = null }
                Btn("⬇ Download repo ZIP") { Push.run { saveRepoZip(c, t, r.first, r.second); Push.status = "Saved to phone Downloads" } }
                Btn("Choose zip") { pick.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
                if (files.isNotEmpty()) {
                    Text(files.keys.take(5).joinToString("\n"))
                    OutlinedTextField(msg, { msg = it }, singleLine = true, label = { Text("Commit message") })
                    Button({ push(r.first, r.second) }, enabled = !Push.busy) { Text("Push ${files.size} files") }
                }
            }
        }
    }
}
