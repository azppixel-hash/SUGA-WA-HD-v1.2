package com.suga.wahd

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import org.json.JSONObject

/**
 * Mendengarkan event dari backend (SSE). Saat ada panggilan masuk, aplikasi TIDAK menangani panggilan:
 * hanya mengarahkan ke WhatsApp asli (langsung bila app sedang di layar, lewat notifikasi bila di latar).
 */
class EventService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var call: Call? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannels()
        startForeground(1, NotificationCompat.Builder(this, CH_SERVICE)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("Suga WA HD aktif")
            .setContentText("Memantau pesan & panggilan")
            .setOngoing(true).setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openAppIntent()).build())
        job?.cancel(); call?.cancel()
        job = scope.launch { listen() }
        return START_STICKY
    }

    override fun onDestroy() {
        call?.cancel(); scope.cancel(); super.onDestroy()
    }

    private suspend fun listen() {
        val api = Api(applicationContext, Prefs(applicationContext))
        while (scope.isActive) {
            try {
                val c = api.sse.newCall(api.req("/api/events").build())
                call = c
                c.execute().use { r ->
                    if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                    val src = r.body!!.source()
                    while (!src.exhausted()) {
                        val line = src.readUtf8Line() ?: break
                        if (line.startsWith("data:")) {
                            runCatching { handle(JSONObject(line.substring(5).trim())) }
                        }
                    }
                }
            } catch (_: Exception) { /* backend mati / koneksi putus: coba lagi */ }
            delay(3000)
        }
    }

    private fun handle(e: JSONObject) {
        Bus.events.tryEmit(e)
        when (e.optString("type")) {
            "call" -> if (e.optString("status") == "offer") onCall(e)
            "message" -> {
                val m = e.optJSONObject("message") ?: return
                if (m.optBoolean("fromMe") || Bus.openJid == m.optString("jid")) return
                val chat = e.optJSONObject("chat")
                val title = chat?.optString("name").takeUnless { it.isNullOrBlank() } ?: "Pesan baru"
                val body = chat?.optString("lastText").orEmpty()
                post(m.optString("jid").hashCode(), CH_MSG, title, body, openAppIntent(), false)
            }
        }
    }

    private fun onCall(e: JSONObject) {
        val who = e.optString("from").substringBefore('@')
        val kind = if (e.optBoolean("isVideo")) "Panggilan video" else "Panggilan suara"
        val wa = waLaunchIntent(this) ?: return
        if (Bus.appVisible) { // app di layar: boleh langsung membuka WhatsApp
            startActivity(wa)
            return
        }
        val pi = PendingIntent.getActivity(this, 2, wa, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        post(2, CH_CALL, "$kind masuk", "$who — ketuk untuk menjawab di WhatsApp", pi, true)
    }

    private fun post(id: Int, ch: String, title: String, text: String, pi: PendingIntent, full: Boolean) {
        val b = NotificationCompat.Builder(this, ch)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(pi).setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        if (full) {
            b.setCategory(NotificationCompat.CATEGORY_CALL).setFullScreenIntent(pi, true).setTimeoutAfter(45_000)
        }
        getSystemService(NotificationManager::class.java).notify(id, b.build())
    }

    private fun openAppIntent() = PendingIntent.getActivity(
        this, 1, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, "Layanan", NotificationManager.IMPORTANCE_MIN))
        nm.createNotificationChannel(NotificationChannel(CH_MSG, "Pesan", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_CALL, "Panggilan", NotificationManager.IMPORTANCE_HIGH))
    }

    companion object {
        private const val CH_SERVICE = "service"
        private const val CH_MSG = "msg"
        private const val CH_CALL = "call"
        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, EventService::class.java))
        }
    }
}
