package com.suga.wahd

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SugaTheme { Root(vm) } }
    }

    override fun onStart() { super.onStart(); Bus.appVisible = true }
    override fun onStop() { Bus.appVisible = false; super.onStop() }
}

@Composable
private fun Root(vm: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        if (vm.configured) EventService.start(ctx)
        vm.toasts.collect { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
    }

    val chat = vm.openChat
    if (chat != null) {
        BackHandler { vm.closeChat() }
        ChatScreen(vm, chat)
        return
    }

    val tabs = listOf(
        Icons.Rounded.ChatBubble to "Chat",
        Icons.Rounded.Videocam to "Status HD",
        Icons.Rounded.Link to "Tautkan",
        Icons.Rounded.Settings to "Setelan"
    )
    val pager = rememberPagerState(initialPage = if (vm.configured) 0 else 3) { tabs.size }

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 1) { page ->
            when (page) {
                0 -> ChatsScreen(vm)
                1 -> StatusScreen(vm)
                2 -> LinkScreen(vm)
                else -> SettingsScreen(vm) { EventService.start(ctx); scope.launch { pager.animateScrollToPage(2) } }
            }
        }
        Box(Modifier.navigationBarsPadding()) {
            PillNav(pager, tabs) { scope.launch { pager.animateScrollToPage(it) } }
        }
    }
}
