package com.kendang.realpads

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Mode FULL LAYAR (pilihan, tersimpan). Nyala: isi app memenuhi layar sampai ke area poni/lubang kamera (tidak ada pita hitam
 * di atas/bawah) dan jarak aman sistem dilepas; hanya bar atas (sakelar mode) yang tetap diberi jarak poni supaya tombolnya tidak
 * tertutup. Mati: perilaku seperti biasa. Diterapkan ke jendela lewat MainActivity.applyWindowMode().
 */
object FullscreenState {
    private const val PREFS = "ui_prefs"
    private const val KEY = "fullscreen"
    var on by mutableStateOf(false)
        private set
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        on = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
        loaded = true
    }

    fun set(context: Context, value: Boolean) {
        load(context)
        on = value
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }
}

/**
 * PONI: tab kecil di tengah tepi atas saat full layar (bar atas & bawah disembunyikan). Diketuk = bar muncul dengan animasi
 * (lihat MainActivity). Diletakkan tepat di bawah poni/kamera perangkat bila ada.
 */
@Composable
fun FullscreenPoni(open: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val accent = ThemeState.accentColor
    val rot by animateFloatAsState(if (open) 180f else 0f, tween(220), label = "poniArrow")
    Row(
        modifier
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Top))
            .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
            .background(PanelColor.copy(alpha = 0.92f))
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text("MIXJOS", color = accent, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
        Icon(Icons.Filled.KeyboardArrowDown, "Tampilkan bar", tint = Color.White, modifier = Modifier.size(16.dp).rotate(rot))
    }
}
