package com.suga.wahd

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    val api = Api(app, prefs)

    var configured by mutableStateOf(prefs.apiKey.isNotBlank())
    var connection by mutableStateOf("unknown")
    var chats by mutableStateOf<List<Chat>>(emptyList())
    var openChat by mutableStateOf<Chat?>(null)
    var messages by mutableStateOf<List<Msg>>(emptyList())
    var contacts by mutableStateOf<List<Chat>>(emptyList())
    var statuses by mutableStateOf<List<StatusItem>>(emptyList())
    var accountStatusPrivacy by mutableStateOf("")
    var privacyBusy by mutableStateOf(false)
    var statusPreview by mutableStateOf<Bitmap?>(null)
    var statusPreviewTitle by mutableStateOf("")
    var selectedRecipients by mutableStateOf<Set<String>>(emptySet())
    var statusAudience by mutableStateOf("all")
    private var recipientsInitialized = false
    var qr by mutableStateOf<String?>(null)
    var pairingCode by mutableStateOf<String?>(null)
    var transfer by mutableStateOf<Transfer?>(null)
    val toasts = MutableSharedFlow<String>(extraBufferCapacity = 8)

    init {
        viewModelScope.launch {
            var tick = 0
            while (true) {
                if (configured) {
                    try {
                        val s = api.status()
                        connection = s.optString("connection", "unknown")
                        if (connection == "qr") qr = runCatching { api.qr() }.getOrNull() else qr = null
                        if (connection == "connected") {
                            pairingCode = null
                            if (tick % 5 == 0) { refreshChats(); refreshStatusData() }
                        }
                    } catch (e: ApiException) {
                        connection = "offline"
                    }
                }
                tick++
                delay(3000)
            }
        }
        viewModelScope.launch {
            Bus.events.collect { e ->
                when (e.optString("type")) {
                    "connection" -> connection = e.optString("connection", connection)
                    "message" -> {
                        val chat = e.optJSONObject("chat")?.let(::parseChat)
                        val msg = e.optJSONObject("message")?.let(::parseMsg)
                        if (chat != null) {
                            chats = (chats.filter { it.jid != chat.jid } + chat).sortedByDescending { it.lastTs }
                        }
                        if (msg != null && openChat?.jid == msg.jid) {
                            addMessage(msg)
                            api.markRead(msg.jid)
                        }
                    }
                }
            }
        }
    }

    private fun addMessage(m: Msg) {
        if (messages.none { it.id == m.id }) messages = (messages + m).sortedBy { it.ts }
    }

    private fun say(s: String) { toasts.tryEmit(s) }

    fun saveSettings(url: String, key: String) {
        prefs.baseUrl = url; prefs.apiKey = key
        configured = key.isNotBlank()
        connection = "unknown"
    }

    fun refreshChats() = viewModelScope.launch {
        runCatching { chats = api.chats() }
    }

    fun refreshStatusData() = viewModelScope.launch {
        runCatching { contacts = api.contacts() }
        runCatching { statuses = api.statuses() }
        runCatching { accountStatusPrivacy = api.statusPrivacy().value }
        if (!recipientsInitialized && contacts.isNotEmpty()) {
            selectedRecipients = contacts.map { it.jid }.toSet()
            recipientsInitialized = true
        }
    }

    fun updateAccountStatusPrivacy(value: String) = viewModelScope.launch {
        if (privacyBusy) return@launch
        privacyBusy = true
        try {
            val result = api.updateStatusPrivacy(value)
            accountStatusPrivacy = result.value
            if (result.confirmed || result.value == value) say("Privasi Status WhatsApp berhasil dikonfirmasi: ${value}")
            else say("Perubahan belum dapat dikonfirmasi oleh WhatsApp")
        } catch (e: ApiException) {
            say(e.message ?: "Gagal mengubah privasi Status")
            runCatching { accountStatusPrivacy = api.statusPrivacy().value }
        } finally { privacyBusy = false }
    }

    fun viewStatus(st: StatusItem) = viewModelScope.launch {
        try {
            if (st.type == "image") {
                val bytes = api.statusMedia(st.jid, st.id)
                statusPreview = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                statusPreviewTitle = st.sender
            } else if (st.type == "video") {
                api.playStatusVideo(st.jid, st.id)
            } else {
                say("Jenis status ini belum didukung untuk pratinjau.")
            }
        } catch (e: ApiException) { say(e.message ?: "Gagal membuka status") }
    }

    fun closeStatusPreview() { statusPreview = null }

    fun setRecipient(jid: String, enabled: Boolean) {
        selectedRecipients = if (enabled) selectedRecipients + jid else selectedRecipients - jid
    }

    fun selectAudience(mode: String) {
        recipientsInitialized = true
        statusAudience = mode
        selectedRecipients = when (mode) {
            "all" -> contacts.map { it.jid }.toSet()
            else -> emptySet()
        }
    }

    fun requestPairing(phone: String) = viewModelScope.launch {
        try { pairingCode = api.pairing(phone) } catch (e: ApiException) { say(e.message ?: "Gagal") }
    }

    fun open(c: Chat) {
        openChat = c
        Bus.openJid = c.jid
        messages = emptyList()
        viewModelScope.launch {
            try { messages = api.messages(c.jid) } catch (e: ApiException) { say(e.message ?: "Gagal memuat") }
            api.markRead(c.jid)
            chats = chats.map { if (it.jid == c.jid) it.copy(unread = 0) else it }
        }
    }

    fun openNumber(number: String) {
        val digits = number.filter { it.isDigit() }
        if (digits.length < 6) { say("Nomor tidak valid"); return }
        open(Chat("$digits@s.whatsapp.net", digits, "", 0, 0))
    }

    fun closeChat() { openChat = null; Bus.openJid = null; refreshChats() }

    fun sendText(text: String) {
        val jid = openChat?.jid ?: return
        if (text.isBlank()) return
        viewModelScope.launch {
            try { addMessage(api.sendText(jid, text)) } catch (e: ApiException) { say(e.message ?: "Gagal mengirim") }
        }
    }

    fun sendFile(uri: Uri, asMedia: Boolean) {
        val jid = openChat?.jid ?: return
        val (name, _) = api.meta(uri)
        viewModelScope.launch {
            transfer = Transfer("Mengunggah $name", 0f)
            try {
                val m = api.sendFile(jid, uri, asMedia) { p ->
                    transfer = if (p >= 1f) Transfer("Mengirim $name ke WhatsApp…", -1f) else Transfer("Mengunggah $name", p)
                }
                addMessage(m)
                say("Terkirim: $name")
            } catch (e: ApiException) {
                say(e.message ?: "Gagal mengirim file")
            } finally { transfer = null }
        }
    }

    fun uploadStatus(uri: Uri, caption: String) {
        val (name, _) = api.meta(uri)
        viewModelScope.launch {
            transfer = Transfer("Mengunggah $name", 0f)
            try {
                val msg = api.uploadStatus(uri, caption, selectedRecipients.toList()) { p ->
                    transfer = if (p >= 1f) Transfer("Mengirim ke WhatsApp…", -1f) else Transfer("Mengunggah $name", p)
                }
                say(msg)
            } catch (e: ApiException) {
                say(e.message ?: "Gagal upload")
            } finally { transfer = null }
        }
    }

    fun download(m: Msg) = viewModelScope.launch {
        say("Mengunduh…")
        try { say("Tersimpan di Download/SugaWAHD: ${api.download(m)}") }
        catch (e: ApiException) { say(e.message ?: "Gagal mengunduh") }
    }
}
