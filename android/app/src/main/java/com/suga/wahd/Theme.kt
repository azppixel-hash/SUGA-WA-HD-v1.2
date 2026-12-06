package com.suga.wahd

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

val Bg = Color(0xFF0B0F14)
val Surface1 = Color(0xFF141A22)
val Surface2 = Color(0xFF1C242F)
val Accent = Color(0xFF2BD9A8)
val Accent2 = Color(0xFF3FA9F5)
val Gold = Color(0xFFE8C97A)
val TextHi = Color(0xFFF2F5F8)
val TextLo = Color(0xFF8A97A6)
val AccentBrush = Brush.linearGradient(listOf(Accent, Accent2))

@Composable
fun SugaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent, onPrimary = Color.Black, secondary = Accent2,
            background = Bg, onBackground = TextHi, surface = Surface1, onSurface = TextHi,
            surfaceVariant = Surface2, onSurfaceVariant = TextLo, error = Color(0xFFFF6B6B)
        ),
        content = content
    )
}

@Composable
fun Header(title: String, subtitle: String = "", trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp, color = TextHi)
            if (subtitle.isNotEmpty()) Text(subtitle, fontSize = 13.sp, color = TextLo)
        }
        trailing()
    }
}

@Composable
fun Avatar(name: String, size: Int = 48) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(AccentBrush),
        contentAlignment = Alignment.Center
    ) {
        Text(
            name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
            color = Color.Black, fontWeight = FontWeight.Bold, fontSize = (size / 2.4).sp
        )
    }
}

@Composable
fun Card2(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Surface1).padding(18.dp),
        content = content
    )
}

fun connectionLabel(c: String) = when (c) {
    "connected" -> "Terhubung"
    "qr" -> "Menunggu tautan (QR)"
    "pairing" -> "Menunggu kode pairing"
    "reconnecting" -> "Menyambung ulang…"
    "logged_out" -> "Keluar — tautkan ulang"
    "starting" -> "Memulai…"
    "offline" -> "Backend tidak terjangkau"
    else -> "Memeriksa…"
}

/**
 * Navigasi bawah dengan "pointer" berbentuk pil yang mengikuti gerakan swipe ViewPager:
 * posisi = currentPage + currentPageOffsetFraction, melebar sedikit di tengah perpindahan.
 */
@Composable
fun PillNav(pager: PagerState, items: List<Pair<ImageVector, String>>, onSelect: (Int) -> Unit) {
    val noRipple = remember { MutableInteractionSource() }
    BoxWithConstraints(
        Modifier.padding(horizontal = 18.dp, vertical = 10.dp).fillMaxWidth().height(66.dp)
            .clip(RoundedCornerShape(33.dp)).background(Surface1)
    ) {
        val tabW = maxWidth / items.size
        val pos = pager.currentPage + pager.currentPageOffsetFraction
        val stretch = 1f + 0.3f * (2f * abs(pager.currentPageOffsetFraction)).coerceIn(0f, 1f)
        Box(
            Modifier
                .offset(x = tabW * pos - tabW * ((stretch - 1f) / 2f))
                .width(tabW * stretch).fillMaxHeight().padding(6.dp)
                .clip(RoundedCornerShape(27.dp)).background(AccentBrush)
        )
        Row(Modifier.fillMaxSize()) {
            items.forEachIndexed { i, (icon, label) ->
                val sel = (1f - abs(pos - i)).coerceIn(0f, 1f)
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .clickable(interactionSource = noRipple, indication = null) { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        icon, label, Modifier.size(24.dp).scale(1f + 0.15f * sel),
                        tint = lerp(TextLo, Color.Black, sel)
                    )
                    Text(
                        label, fontSize = 11.sp, fontWeight = if (sel > 0.5f) FontWeight.SemiBold else FontWeight.Normal,
                        color = lerp(TextLo, Color.Black, sel)
                    )
                }
            }
        }
    }
}
