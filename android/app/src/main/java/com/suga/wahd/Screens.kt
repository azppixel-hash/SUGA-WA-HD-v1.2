package com.suga.wahd

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Accent, unfocusedBorderColor = Surface2,
    focusedContainerColor = Surface2, unfocusedContainerColor = Surface2,
    cursorColor = Accent, focusedLabelColor = Accent
)

@Composable
private fun TransferBar(t: Transfer?) {
    if (t == null) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)) {
        Text(t.label, color = TextLo, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        if (t.progress < 0f) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent, trackColor = Surface2)
        else LinearProgressIndicator(progress = { t.progress }, modifier = Modifier.fillMaxWidth(), color = Accent, trackColor = Surface2)
    }
}

// ============================ CHAT LIST ============================
@Composable
fun ChatsScreen(vm: AppViewModel) {
    var showNew by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Header("Chat", connectionLabel(vm.connection)) {
                IconButton(onClick = { vm.refreshChats() }) { Icon(Icons.Rounded.Refresh, "Segarkan", tint = TextLo) }
            }
            when {
                !vm.configured -> Empty("Atur URL & API key backend di tab Setelan.")
                vm.connection != "connected" -> Empty("Belum terhubung ke WhatsApp. Buka tab Tautkan.")
                vm.chats.isEmpty() -> Empty("Belum ada percakapan. Pesan yang masuk (atau tombol ✎) akan muncul di sini.")
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 90.dp)) {
                    items(vm.chats, key = { it.jid }) { c -> ChatRow(c) { vm.open(c) } }
                }
            }
        }
        FloatingActionButton(
            onClick = { showNew = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
            containerColor = Accent, contentColor = Color.Black, shape = CircleShape
        ) { Icon(Icons.Rounded.Edit, "Chat baru") }
    }
    if (showNew) {
        var number by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNew = false },
            containerColor = Surface1,
            title = { Text("Chat baru") },
            text = {
                OutlinedTextField(
                    number, { number = it }, label = { Text("Nomor (mis. 6281234567890)") },
                    singleLine = true, colors = fieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                )
            },
            confirmButton = { TextButton({ showNew = false; vm.openNumber(number) }) { Text("Buka", color = Accent) } },
            dismissButton = { TextButton({ showNew = false }) { Text("Batal", color = TextLo) } }
        )
    }
}

@Composable
private fun Empty(text: String) {
    Box(Modifier.fillMaxSize().padding(36.dp), contentAlignment = Alignment.Center) {
        Text(text, color = TextLo, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun ChatRow(c: Chat, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(c.name)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(c.name, color = TextHi, fontWeight = FontWeight.Medium, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(c.lastText, color = TextLo, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(fmtTime(c.lastTs), color = if (c.unread > 0) Accent else TextLo, fontSize = 11.sp)
            if (c.unread > 0) {
                Spacer(Modifier.height(4.dp))
                Box(Modifier.clip(CircleShape).background(Accent).padding(horizontal = 7.dp, vertical = 2.dp)) {
                    Text(c.unread.toString(), color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// ============================ CHAT DETAIL ============================
@Composable
fun ChatScreen(vm: AppViewModel, chat: Chat) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf("doc") }
    val listState = rememberLazyListState()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) vm.sendFile(uri, asMedia = mode == "media")
    }
    fun pick(m: String, vararg types: String) { mode = m; picker.launch(arrayOf(*types)) }

    LaunchedEffect(vm.messages.size) {
        if (vm.messages.isNotEmpty()) listState.animateScrollToItem(vm.messages.size - 1)
    }

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ vm.closeChat() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", tint = TextHi) }
            Avatar(chat.name, 40)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(chat.name, color = TextHi, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(connectionLabel(vm.connection), color = TextLo, fontSize = 11.sp)
            }
            // Panggilan suara/video selalu dialihkan ke WhatsApp asli
            IconButton({ waChatIntent(ctx, chat.jid)?.let { ctx.startActivity(it) } }) { Icon(Icons.Rounded.Call, "Telepon di WhatsApp", tint = Accent) }
            IconButton({ waChatIntent(ctx, chat.jid)?.let { ctx.startActivity(it) } }) { Icon(Icons.Rounded.Videocam, "Video call di WhatsApp", tint = Accent) }
        }

        LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(vertical = 8.dp)) {
            items(vm.messages, key = { it.id }) { m -> Bubble(m) { vm.download(m) } }
        }

        TransferBar(vm.transfer)

        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.AttachFile, "Lampirkan", tint = Accent) }
                DropdownMenu(menu, { menu = false }, Modifier.background(Surface2)) {
                    DropdownMenuItem({ Text("Foto & video (kualitas asli)") }, { menu = false; pick("media", "image/*", "video/*") },
                        leadingIcon = { Icon(Icons.Rounded.Movie, null, tint = Accent) })
                    DropdownMenuItem({ Text("Dokumen / file lain") }, { menu = false; pick("doc", "*/*") },
                        leadingIcon = { Icon(Icons.Rounded.Description, null, tint = Gold) })
                }
            }
            OutlinedTextField(
                text, { text = it }, Modifier.weight(1f), placeholder = { Text("Ketik pesan", color = TextLo) },
                shape = RoundedCornerShape(24.dp), colors = fieldColors(), maxLines = 5
            )
            Spacer(Modifier.width(6.dp))
            IconButton(
                onClick = { vm.sendText(text); text = "" },
                modifier = Modifier.size(48.dp).clip(CircleShape).background(AccentBrush)
            ) { Icon(Icons.AutoMirrored.Rounded.Send, "Kirim", tint = Color.Black) }
        }
    }
}

@Composable
private fun Bubble(m: Msg, onDownload: () -> Unit) {
    val mine = m.fromMe
    val shape = RoundedCornerShape(18.dp, 18.dp, if (mine) 4.dp else 18.dp, if (mine) 18.dp else 4.dp)
    val fill: Brush = if (mine) Brush.linearGradient(listOf(Color(0xFF1E8F76), Color(0xFF1A6F9E))) else SolidColor(Surface2)
    val isMedia = m.type in listOf("image", "video", "document", "audio")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
    ) {
        Column(Modifier.widthIn(max = 300.dp).clip(shape).background(fill, shape).padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (isMedia) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        when (m.type) { "video" -> Icons.Rounded.Movie; "image" -> Icons.Rounded.Image; "audio" -> Icons.Rounded.Mic; else -> Icons.Rounded.Description },
                        null, tint = Gold, modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(
                            m.fileName.ifBlank { when (m.type) { "video" -> "Video"; "image" -> "Foto"; else -> "Audio" } },
                            color = TextHi, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        if (m.size > 0) Text(fmtSize(m.size), color = Color(0xCCFFFFFF), fontSize = 11.sp)
                    }
                    IconButton(onDownload, Modifier.size(36.dp)) { Icon(Icons.Rounded.Download, "Unduh", tint = TextHi) }
                }
            }
            if (m.text.isNotBlank()) Text(m.text, color = TextHi, fontSize = 15.sp, lineHeight = 21.sp)
            Text(fmtTime(m.ts), color = Color(0x99FFFFFF), fontSize = 10.sp, modifier = Modifier.align(Alignment.End))
        }
    }
}

// ============================ STATUS HD ============================
@Composable
fun StatusScreen(vm: AppViewModel) {
    var picked by remember { mutableStateOf<Uri?>(null) }
    var caption by remember { mutableStateOf("") }
    var showRecipients by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked = it ?: picked }
    val info = picked?.let { vm.api.meta(it) }
    val busy = vm.transfer != null

    LaunchedEffect(vm.connection) {
        if (vm.connection == "connected") vm.refreshStatusData()
    }

    Column(Modifier.fillMaxSize()) {
        Header("Status HD", "Status WhatsApp & privasi penerima") {
            IconButton(onClick = { vm.refreshStatusData() }) { Icon(Icons.Rounded.Refresh, "Segarkan", tint = TextLo) }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card2 {
                    Text("Privasi Status akun WhatsApp", color = TextHi, fontWeight = FontWeight.SemiBold)
                    val privacyOptions = listOf(
                        "all" to "Semua orang (all)",
                        "contacts" to "Kontak saya (contacts)",
                        "contact_blacklist" to "Kontak saya kecuali… (contact_blacklist)",
                        "none" to "Tidak ada (none)"
                    )
                    Text("Data dibaca langsung dari sesi WhatsApp tertaut. Nilai saat ini: ${vm.accountStatusPrivacy.ifBlank { "belum terbaca" }}", color = TextLo, fontSize = 12.sp)
                    privacyOptions.forEach { (value, label) ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = !vm.privacyBusy && vm.connection == "connected") { vm.updateAccountStatusPrivacy(value) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(vm.accountStatusPrivacy == value, { vm.updateAccountStatusPrivacy(value) }, enabled = !vm.privacyBusy && vm.connection == "connected", colors = RadioButtonDefaults.colors(selectedColor = Accent))
                            Text(label, color = TextLo, fontSize = 12.sp)
                        }
                    }
                    Text("Catatan: Baileys dapat membaca dan mengubah kategori privasi, tetapi tidak mengekspos daftar kontak pengecualian/pilihan khusus. Untuk mengelola daftar nama tersebut, periksa WhatsApp resmi. Perubahan kategori di sini tetap harus dikonfirmasi ulang dari WhatsApp.", color = TextLo, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }
            item {
                Card2 {
                    Text("Buat status", color = TextHi, fontWeight = FontWeight.SemiBold)
                    Box(
                        Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(16.dp)).background(Surface2)
                            .clickable(enabled = !busy) { picker.launch(arrayOf("video/*")) },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.CloudUpload, null, tint = Accent, modifier = Modifier.size(34.dp))
                            Text(info?.first ?: "Pilih video", color = TextHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (info != null && info.second > 0) Text(fmtSize(info.second), color = TextLo, fontSize = 12.sp)
                        }
                    }
                    OutlinedTextField(caption, { caption = it }, Modifier.fillMaxWidth(), label = { Text("Caption (opsional)") }, colors = fieldColors(), maxLines = 3)
                    Text("Siapa yang dapat melihat status ini?", color = TextHi, fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(vm.statusAudience == "all", { vm.selectAudience("all") }, colors = RadioButtonDefaults.colors(selectedColor = Accent))
                        Text("Semua kontak", color = TextLo, fontSize = 12.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(vm.statusAudience == "except", { vm.selectAudience("except"); vm.selectedRecipients = vm.contacts.map { it.jid }.toSet() }, colors = RadioButtonDefaults.colors(selectedColor = Accent))
                        Text("Kontak saya kecuali…", color = TextLo, fontSize = 12.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(vm.statusAudience == "only", { vm.selectAudience("only") }, colors = RadioButtonDefaults.colors(selectedColor = Accent))
                        Text("Hanya bagikan dengan…", color = TextLo, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { showRecipients = !showRecipients; vm.refreshStatusData() }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.People, null); Spacer(Modifier.width(8.dp))
                        Text(if (showRecipients) "Tutup daftar kontak" else "Pilih penerima (${vm.selectedRecipients.size})")
                    }
                    if (showRecipients) {
                        if (vm.contacts.isEmpty()) Text("Kontak belum tersedia. Pastikan WhatsApp terhubung dan sinkronisasi kontak selesai.", color = TextLo, fontSize = 12.sp)
                        vm.contacts.forEach { contact ->
                            Row(Modifier.fillMaxWidth().clickable {
                                vm.setRecipient(contact.jid, contact.jid !in vm.selectedRecipients)
                            }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(contact.jid in vm.selectedRecipients, { vm.setRecipient(contact.jid, it) },
                                    colors = CheckboxDefaults.colors(checkedColor = Accent))
                                Text(contact.name, color = TextHi, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Button(
                        onClick = { picked?.let { vm.uploadStatus(it, caption) } },
                        enabled = picked != null && !busy && vm.connection == "connected" && vm.selectedRecipients.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)
                    ) { Text("Kirim ke Status", fontWeight = FontWeight.SemiBold) }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Status kontak", color = TextHi, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("${vm.statuses.size} tersedia", color = TextLo, fontSize = 11.sp)
                }
            }
            if (vm.statuses.isEmpty()) {
                item { Text("Belum ada status yang diterima backend. Status hanya muncul saat WhatsApp mengirimkannya ke sesi tertaut.", color = TextLo, fontSize = 12.sp) }
            } else {
                items(vm.statuses, key = { it.jid + it.id }) { st ->
                    Card2 {
                        Row(Modifier.fillMaxWidth().clickable { vm.viewStatus(st) }, verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (st.type == "video") Icons.Rounded.Videocam else Icons.Rounded.Image, null, tint = Accent)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(st.sender, color = TextHi, fontWeight = FontWeight.Medium)
                                Text("${st.type.uppercase()} • ${fmtTime(st.ts)}", color = TextLo, fontSize = 11.sp)
                                if (st.text.isNotBlank()) Text(st.text, color = TextLo, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
            item {
                TransferBar(vm.transfer)
                Text(
                    "Penerima untuk unggahan ini dipilih dari kontak sesi WhatsApp. Kategori privasi akun ditampilkan dan dapat diubah pada bagian di atas. Daftar pengecualian per kontak tetap dikelola dari WhatsApp resmi.",
                    color = TextLo, fontSize = 11.sp, lineHeight = 16.sp
                )
            }
        }
    }
    vm.statusPreview?.let { bitmap ->
        AlertDialog(
            onDismissRequest = { vm.closeStatusPreview() },
            containerColor = Surface1,
            title = { Text(vm.statusPreviewTitle, color = TextHi) },
            text = {
                Image(bitmap.asImageBitmap(), contentDescription = "Status dari ${vm.statusPreviewTitle}",
                    modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp))
            },
            confirmButton = { TextButton(onClick = { vm.closeStatusPreview() }) { Text("Tutup", color = Accent) } }
        )
    }
}

// ============================ TAUTKAN ============================
fun qrBitmap(text: String, size: Int = 640): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { i -> if (m.get(i % size, i / size)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

@Composable
fun LinkScreen(vm: AppViewModel) {
    var phone by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Header("Tautkan", connectionLabel(vm.connection))
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (vm.connection == "connected") {
                Card2 {
                    Icon(Icons.Rounded.CheckCircle, null, tint = Accent, modifier = Modifier.size(34.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("WhatsApp sudah tertaut.", color = TextHi, fontWeight = FontWeight.Medium)
                }
            } else {
                Card2 {
                    Text("Tautkan dengan nomor telepon", color = TextHi, fontWeight = FontWeight.SemiBold)
                    Text("Cocok bila WhatsApp ada di HP yang sama dengan aplikasi ini.", color = TextLo, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        phone, { phone = it }, Modifier.fillMaxWidth(), label = { Text("Nomor, mis. 6281234567890") },
                        singleLine = true, colors = fieldColors(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        { vm.requestPairing(phone) }, Modifier.fillMaxWidth().height(48.dp),
                        enabled = vm.configured && phone.filter { it.isDigit() }.length >= 8,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)
                    ) { Text("Minta kode pairing") }
                    vm.pairingCode?.let {
                        Spacer(Modifier.height(14.dp))
                        Text(it, color = Gold, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp,
                            modifier = Modifier.align(Alignment.CenterHorizontally))
                        Text("WhatsApp › Perangkat tertaut › Tautkan perangkat › Tautkan dengan nomor telepon", color = TextLo, fontSize = 12.sp)
                    }
                }
                vm.qr?.let { qr ->
                    val bmp = remember(qr) { qrBitmap(qr) }
                    Card2 {
                        Text("Atau pindai QR dari HP lain", color = TextHi, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(10.dp))
                        Image(bmp.asImageBitmap(), "QR", Modifier.size(240.dp).clip(RoundedCornerShape(12.dp)).align(Alignment.CenterHorizontally))
                    }
                }
            }
        }
    }
}

// ============================ SETELAN ============================
@Composable
fun SettingsScreen(vm: AppViewModel, onSaved: () -> Unit) {
    val ctx = LocalContext.current
    var url by remember { mutableStateOf(vm.prefs.baseUrl) }
    var key by remember { mutableStateOf(vm.prefs.apiKey) }
    Column(Modifier.fillMaxSize()) {
        Header("Setelan", "Koneksi ke backend lokal")
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card2 {
                OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("URL backend") }, singleLine = true, colors = fieldColors())
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text("API key (dari .env)") }, singleLine = true, colors = fieldColors())
                Spacer(Modifier.height(14.dp))
                Button(
                    { vm.saveSettings(url, key); onSaved() }, Modifier.fillMaxWidth().height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)
                ) { Text("Simpan & sambungkan") }
            }
            Card2 {
                Text("Panggilan", color = TextHi, fontWeight = FontWeight.SemiBold)
                Text(
                    "Panggilan suara/video tidak ditangani aplikasi ini. Saat ada panggilan masuk, kamu diarahkan ke WhatsApp asli.",
                    color = TextLo, fontSize = 12.sp, lineHeight = 17.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton({ waLaunchIntent(ctx)?.let { ctx.startActivity(it) } }, Modifier.fillMaxWidth()) {
                    Text("Buka WhatsApp", color = Accent)
                }
            }
        }
    }
}
