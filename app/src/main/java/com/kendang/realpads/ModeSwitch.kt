package com.kendang.realpads

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Sakelar mode kiri-kanan di bagian ATAS layar: [ MIXER | YOUTUBE ].
 * Penanda (kotak berwarna TEMA) bergeser halus ke kanan saat YOUTUBE dipilih dan kembali ke kiri saat MIXER dipilih,
 * jadi jelas mode mana yang sedang aktif. Posisi penanda mengikuti keadaan sebenarnya ([ytMode]); bila perpindahan ditolak
 * (mis. floating aktif) penanda tidak ikut pindah.
 */
@Composable
fun ModeSwitch(ytMode: Boolean, onSelect: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val accent = ThemeState.accentColor
    val pos by animateFloatAsState(
        targetValue = if (ytMode) 1f else 0f,
        animationSpec = tween(280, easing = FastOutSlowInEasing),
        label = "modeSwitchPos"
    )
    BoxWithConstraints(
        modifier
            .height(40.dp)
            .background(PanelColor, BtnShape)
            .padding(3.dp)
    ) {
        val half = maxWidth / 2
        // Penanda yang bergeser.
        Box(
            Modifier
                .offset(x = half * pos)
                .width(half)
                .fillMaxHeight()
                .background(accent, BtnShape)
        )
        Row(Modifier.fillMaxSize()) {
            ModeLabel("MIXER", !ytMode, Modifier.weight(1f)) { onSelect(false) }
            ModeLabel("YOUTUBE", ytMode, Modifier.weight(1f)) { onSelect(true) }
        }
    }
}

@Composable
private fun ModeLabel(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val accent = ThemeState.accentColor
    val fg by animateColorAsState(
        targetValue = if (selected) bestTextColorFor(accent) else Color.White,
        animationSpec = tween(200),
        label = "modeLabelColor"
    )
    Box(
        modifier
            .fillMaxHeight()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
    }
}

/**
 * Baris atas layar utama: sakelar mode di tengah (lebar dibatasi di layar lebar) + tombol PANAH di ujung kanan.
 *  - Di bar biasa, panah (ke atas) = sembunyikan bar -> mode FULL LAYAR (isi memenuhi layar, tinggal poni MIXJOS di atas).
 *  - Di bar yang dibuka dari poni ([onExitFullscreen] != null): panah = tutup bar lagi (tetap full layar), dan tombol di
 *    sebelahnya = keluar dari full layar.
 * [cutoutPad]: beri jarak poni/kamera bila bar digambar di atas isi layar penuh (latarnya tetap sampai tepi atas).
 */
@Composable
fun ModeSwitchBar(
    ytMode: Boolean,
    onSelect: (Boolean) -> Unit,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
    cutoutPad: Boolean = false,
    onExitFullscreen: (() -> Unit)? = null
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(CtrlPanelColor)
            .then(
                if (cutoutPad) Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                else Modifier
            )
            .padding(horizontal = GroupOuterPaddingH, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            ModeSwitch(ytMode, onSelect, Modifier.widthIn(max = 420.dp).fillMaxWidth())
        }
        if (onExitFullscreen != null) BarIconBtn(Icons.Filled.FullscreenExit, "Keluar full layar", onExitFullscreen)
        BarIconBtn(Icons.Filled.KeyboardArrowUp, if (onExitFullscreen != null) "Tutup bar" else "Sembunyikan bar (full layar)", onCollapse)
    }
}

/** Tombol ikon persegi 40dp di bar atas (bentuk & tinggi sama dengan sakelar mode). */
@Composable
private fun BarIconBtn(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(BtnShape).background(PanelColor).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, desc, tint = Color.White, modifier = Modifier.size(22.dp)) }
}
