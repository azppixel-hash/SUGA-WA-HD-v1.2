package com.suga.wahd

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class Chat(val jid: String, val name: String, val lastText: String, val lastTs: Long, val unread: Int)

data class Msg(
    val id: String, val jid: String, val fromMe: Boolean, val ts: Long, val type: String,
    val text: String, val fileName: String, val size: Long
)

data class StatusItem(val id: String, val jid: String, val sender: String, val ts: Long, val type: String, val text: String)
data class StatusPrivacy(val value: String, val confirmed: Boolean = false)
data class Transfer(val label: String, val progress: Float) // progress < 0 = indeterminate

class ApiException(message: String) : Exception(message)

object Bus {
    val events = MutableSharedFlow<JSONObject>(extraBufferCapacity = 64)
    @Volatile var appVisible = false
    @Volatile var openJid: String? = null
}

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("suga", Context.MODE_PRIVATE)
    var baseUrl: String
        get() = sp.getString("url", "http://127.0.0.1:8787") ?: "http://127.0.0.1:8787"
        set(v) { sp.edit().putString("url", v.trim()).apply() }
    var apiKey: String
        get() = sp.getString("key", "") ?: ""
        set(v) { sp.edit().putString("key", v.trim()).apply() }
}

fun parseChat(o: JSONObject) = Chat(
    o.getString("jid"), o.optString("name", ""), o.optString("lastText", ""),
    o.optLong("lastTs"), o.optInt("unread")
)

fun parseMsg(o: JSONObject) = Msg(
    o.getString("id"), o.getString("jid"), o.optBoolean("fromMe"), o.optLong("ts"),
    o.optString("type", "text"), o.optString("text", ""), o.optString("fileName", ""), o.optLong("size")
)

/** Body multipart yang di-stream dari Uri (tanpa memuat file ke memori) dengan callback progres. */
private class UriBody(
    private val cr: ContentResolver, private val uri: Uri, private val mime: String,
    private val size: Long, private val onProgress: (Float) -> Unit
) : RequestBody() {
    override fun contentType() = mime.toMediaTypeOrNull()
    override fun contentLength() = size
    override fun writeTo(sink: BufferedSink) {
        val input = cr.openInputStream(uri) ?: throw java.io.IOException("Tidak bisa membuka file")
        input.use {
            val buf = ByteArray(128 * 1024)
            var sent = 0L
            var lastPct = -1
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                sink.write(buf, 0, n)
                sent += n
                if (size > 0) {
                    val pct = (sent * 100 / size).toInt()
                    if (pct != lastPct) { lastPct = pct; onProgress(pct / 100f) }
                }
            }
        }
    }
}

class Api(private val ctx: Context, private val prefs: Prefs) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    /** Untuk upload/unduh besar: tanpa batas waktu tulis, tunggu respons sampai 60 menit. */
    private val slow = http.newBuilder()
        .writeTimeout(0, TimeUnit.SECONDS).readTimeout(60, TimeUnit.MINUTES).build()
    /** Untuk SSE: heartbeat server tiap 20 dtk, putus jika hening 60 dtk. */
    val sse: OkHttpClient = http.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()

    fun req(path: String): Request.Builder = try {
        Request.Builder().url(prefs.baseUrl.trimEnd('/') + path).header("x-api-key", prefs.apiKey)
    } catch (e: IllegalArgumentException) {
        throw ApiException("URL backend tidak valid")
    }

    private suspend fun exec(rb: Request.Builder, client: OkHttpClient = http): JSONObject =
        withContext(Dispatchers.IO) {
            try {
                client.newCall(rb.build()).execute().use { r ->
                    val body = r.body?.string().orEmpty()
                    val j = runCatching { JSONObject(body) }.getOrElse { JSONObject() }
                    if (!r.isSuccessful && r.code != 202) {
                        throw ApiException(j.optString("error", j.optString("message", "HTTP ${r.code}")))
                    }
                    j
                }
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                throw ApiException(e.message ?: "Tidak dapat terhubung ke backend")
            }
        }

    private fun jsonBody(o: JSONObject) = o.toString().toRequestBody("application/json".toMediaTypeOrNull())

    suspend fun status(): JSONObject = exec(req("/api/status"))

    suspend fun qr(): String? {
        val j = exec(req("/api/qr"))
        return if (j.isNull("qr") || !j.has("qr")) null else j.getString("qr")
    }

    suspend fun pairing(phone: String): String =
        exec(req("/api/pairing-code").post(jsonBody(JSONObject().put("phoneNumber", phone)))).getString("pairingCode")

    suspend fun contacts(): List<Chat> {
        val a = exec(req("/api/contacts")).optJSONArray("contacts") ?: return emptyList()
        return (0 until a.length()).map { o ->
            val c = a.getJSONObject(it)
            Chat(c.getString("jid"), c.optString("name"), "", 0, 0)
        }
    }

    suspend fun statusPrivacy(): StatusPrivacy {
        val j = exec(req("/api/privacy/status"))
        return StatusPrivacy(j.optString("value", ""), j.optBoolean("confirmed", false))
    }

    suspend fun updateStatusPrivacy(value: String): StatusPrivacy {
        val j = exec(req("/api/privacy/status").post(jsonBody(JSONObject().put("value", value))))
        return StatusPrivacy(j.optString("value", ""), j.optBoolean("confirmed", false))
    }

    suspend fun statuses(): List<StatusItem> {
        val a = exec(req("/api/statuses")).optJSONArray("statuses") ?: return emptyList()
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            StatusItem(o.optString("id"), o.optString("jid"), o.optString("sender"),
                o.optLong("ts"), o.optString("type"), o.optString("text"))
        }
    }


    suspend fun statusMedia(jid: String, id: String): ByteArray = withContext(Dispatchers.IO) {
        try {
            val path = "/api/statuses/${Uri.encode(jid)}/${Uri.encode(id)}/media"
            slow.newCall(req(path).build()).execute().use { r ->
                if (!r.isSuccessful) throw ApiException("Gagal mengambil status (HTTP ${r.code})")
                r.body?.bytes() ?: throw ApiException("Media status kosong")
            }
        } catch (e: ApiException) { throw e }
        catch (e: Exception) { throw ApiException(e.message ?: "Gagal mengambil status") }
    }

    suspend fun playStatusVideo(jid: String, id: String) = withContext(Dispatchers.IO) {
        val bytes = statusMedia(jid, id)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "SugaWAHD-status-$id.mp4")
            put(MediaStore.Downloads.MIME_TYPE, "video/mp4")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SugaWAHD")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw ApiException("Tidak bisa menyimpan video status")
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            ?: throw ApiException("Tidak bisa menulis video status")
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
    }

    suspend fun chats(): List<Chat> {
        val a = exec(req("/api/chats")).optJSONArray("chats") ?: return emptyList()
        return (0 until a.length()).map { parseChat(a.getJSONObject(it)) }
    }

    suspend fun messages(jid: String): List<Msg> {
        val a = exec(req("/api/chats/${Uri.encode(jid)}/messages")).optJSONArray("messages") ?: return emptyList()
        return (0 until a.length()).map { parseMsg(a.getJSONObject(it)) }
    }

    suspend fun markRead(jid: String) {
        runCatching { exec(req("/api/chats/${Uri.encode(jid)}/read").post(jsonBody(JSONObject()))) }
    }

    suspend fun sendText(jid: String, text: String): Msg {
        val j = exec(req("/api/chats/${Uri.encode(jid)}/text").post(jsonBody(JSONObject().put("text", text))))
        return parseMsg(j.getJSONObject("message"))
    }

    fun meta(uri: Uri): Pair<String, Long> {
        var name = "file"
        var size = -1L
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0) name = c.getString(ni) ?: name
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
            }
        }
        return name to size
    }

    /** Kirim file apa adanya. asMedia=true -> foto/video sebagai media (seperti WA Web); false -> dokumen. */
    suspend fun sendFile(jid: String, uri: Uri, asMedia: Boolean, onProgress: (Float) -> Unit): Msg {
        val (name, size) = meta(uri)
        val mime = ctx.contentResolver.getType(uri) ?: "application/octet-stream"
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("fileName", name)
            .addFormDataPart("asMedia", asMedia.toString())
            .addFormDataPart("file", name, UriBody(ctx.contentResolver, uri, mime, size, onProgress))
            .build()
        val j = exec(req("/api/chats/${Uri.encode(jid)}/file").post(body), slow)
        return parseMsg(j.getJSONObject("message"))
    }

    suspend fun uploadStatus(uri: Uri, caption: String, recipients: List<String>, onProgress: (Float) -> Unit): String {
        val (name, size) = meta(uri)
        val mime = ctx.contentResolver.getType(uri) ?: "video/mp4"
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("caption", caption)
            .addFormDataPart("recipientJids", org.json.JSONArray(recipients).toString())
            .addFormDataPart("video", name, UriBody(ctx.contentResolver, uri, mime, size, onProgress))
            .build()
        return exec(req("/api/upload").post(body), slow).optString("message", "Terkirim")
    }

    /** Unduh media chat ke folder Download. Mengembalikan nama file. */
    suspend fun download(m: Msg): String = withContext(Dispatchers.IO) {
        val name = m.fileName.ifBlank {
            m.id + when (m.type) { "image" -> ".jpg"; "video" -> ".mp4"; "audio" -> ".ogg"; else -> "" }
        }
        try {
            slow.newCall(req("/api/media/${Uri.encode(m.jid)}/${Uri.encode(m.id)}").build()).execute().use { r ->
                if (!r.isSuccessful) {
                    val msg = runCatching { JSONObject(r.body?.string().orEmpty()).optString("error") }.getOrNull()
                    throw ApiException(if (msg.isNullOrBlank()) "HTTP ${r.code}" else msg)
                }
                val cv = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SugaWAHD")
                }
                val out = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                    ?: throw ApiException("Tidak bisa membuat file di Download")
                ctx.contentResolver.openOutputStream(out)!!.use { os -> r.body!!.byteStream().copyTo(os, 128 * 1024) }
            }
            name
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(e.message ?: "Gagal mengunduh")
        }
    }
}

// ---------- util ----------
fun waLaunchIntent(ctx: Context): Intent? =
    listOf("com.whatsapp", "com.whatsapp.w4b")
        .firstNotNullOfOrNull { ctx.packageManager.getLaunchIntentForPackage(it) }
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

fun waChatIntent(ctx: Context, jid: String): Intent? {
    val number = jid.substringBefore('@')
    if (jid.endsWith("@g.us") || !number.all { it.isDigit() }) return waLaunchIntent(ctx)
    for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
        if (ctx.packageManager.getLaunchIntentForPackage(pkg) != null) {
            return Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$number"))
                .setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    return null
}

fun fmtSize(b: Long): String = when {
    b <= 0 -> ""
    b < 1024 -> "$b B"
    b < 1024L * 1024 -> String.format(Locale.US, "%.0f KB", b / 1024.0)
    b < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", b / 1048576.0)
    else -> String.format(Locale.US, "%.2f GB", b / 1073741824.0)
}

fun fmtTime(sec: Long): String =
    if (sec <= 0) "" else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(sec * 1000))
