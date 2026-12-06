package com.kendang.realpads

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kendang.realpads.skin.MixerBridge
import com.kendang.realpads.skin.SkinHost
import com.kendang.realpads.skin.SkinManager
import com.kendang.realpads.skin.SkinUiState
import com.kendang.realpads.skin.SkinZones
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------------------------------
// BROWSER PENUH + PANEL MIXJOS (hanya di mode YOUTUBE)
//
//  - Layar utama punya sakelar kiri-kanan di atas: [ MIXER | YOUTUBE ] (ModeSwitch.kt). MIXER = halaman tunggal berisi semua
//    setelan (MixAllPage, digulir). YOUTUBE = browser PENUH (WebView memenuhi layar) dan setelan ada di jendela MIXJOS.
//  - Jendela MIXJOS naik dari bawah: ketuk tombol MIXJOS -> muncul, ketuk area gelap / tarik ke bawah / tombol Kembali -> tutup.
//    Browser di bawahnya TIDAK dipasang ulang (WebView tetap di tempat, video tidak terganggu).
//  - Isi jendela = MixAllPage yang SAMA dengan mode MIXER (MIXER, CHANNEL, KOMPRESOR, EQUALIZER, FX ditumpuk, digulir), tanpa tab.
//    TEMA / SKIN / RESET ada di kepala jendela, bentuk tombolnya sama dengan strip navigasi (BtnShape).
//  - RINGAN: saat jendela tertutup tidak ada UI setelan sama sekali (meter dijarangkan, halaman YouTube berhenti mengukur level).
// ---------------------------------------------------------------------------------------------------------------------

/** Keadaan panel MIXJOS (dipakai layar utama). */
object MixjosUi {
    /** Jendela MIXJOS sedang terbuka. */
    var sheetOpen by mutableStateOf(false)

    /** Browser penuh tampil dan jendela MIXJOS tertutup: tidak ada meter yang terlihat -> pengukuran level boleh dijarangkan. */
    val metersHidden: Boolean get() = YtUi.mode && YtUi.browser && !sheetOpen
}

// ---------------------------------------------------------------------------------------------------------------------
// BROWSER PENUH
// ---------------------------------------------------------------------------------------------------------------------

@Composable
private fun BrowserIconBtn(icon: ImageVector, desc: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 40.dp, height = 36.dp).clip(BtnShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, desc, tint = if (enabled) Color.White else TextDim, modifier = Modifier.size(20.dp))
    }
}

/**
 * Browser YouTube layar penuh: WebView memenuhi area, di bawahnya satu baris tipis (mundur, beranda, muat ulang, MIXJOS, tutup).
 * Tombol Kembali sistem: tutup jendela MIXJOS bila terbuka, selain itu mundur di halaman.
 *
 * [visible] = false: browser tetap terpasang (WebView hidup, video/halaman tidak diulang) tapi sedang ditutupi layar MIXER di atasnya
 * (lihat MainActivity). Saat itu tombol Kembali sistem TIDAK boleh ditangani di sini.
 */
@Composable
fun YoutubeBrowser(hostId: String, modifier: Modifier = Modifier, visible: Boolean = true) {
    val ctx = LocalContext.current
    remember { YtUi.ensureLoaded(ctx); 0 }
    val active = rememberYtHostActive(hostId)
    val accent = ThemeState.accentColor

    BackHandler(enabled = visible) {
        when {
            MixjosUi.sheetOpen -> MixjosUi.sheetOpen = false
            YtWeb.canBack -> YtWeb.back()
            // Tidak ada halaman untuk mundur: pindah ke MIXER saja. Pemutar TIDAK ditutup (tombol X yang menutup total),
            // jadi kembali ke YouTube nanti melanjutkan halaman/video yang sama tanpa memuat ulang.
            else -> YtUi.showMixer()
        }
    }

    Column(modifier.background(Color.Black)) {
        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
            if (active) YtWebArea(hostId) else YtElsewhere(hostId)
        }
        // Garis kemajuan muat halaman (tipis)
        Box(Modifier.fillMaxWidth().height(2.dp).background(if (active && YtWeb.loading) accent else CtrlPanelColor))
        Row(
            Modifier.fillMaxWidth().height(40.dp).background(CtrlPanelColor).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrowserIconBtn(Icons.Filled.ArrowBack, "Mundur", active && YtWeb.canBack) { YtWeb.back() }
            // Maju hanya muncul bila ada halaman untuk maju (tombol yang jarang dipakai tidak memenuhi baris)
            if (active && YtWeb.canForward) BrowserIconBtn(Icons.Filled.ArrowForward, "Maju", true) { YtWeb.forward() }
            BrowserIconBtn(Icons.Filled.Home, "Beranda YouTube", active) { YtWeb.home() }
            BrowserIconBtn(Icons.Filled.Refresh, "Muat ulang", active) { YtWeb.reload() }
            Box(Modifier.weight(1f))
            Button(
                onClick = { MixjosUi.sheetOpen = true },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = bestTextColorFor(accent)),
                shape = BtnShape,
                contentPadding = PaddingValues(start = 14.dp, end = 10.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text("MIXJOS", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                Icon(Icons.Filled.KeyboardArrowUp, null, modifier = Modifier.padding(start = 2.dp).size(18.dp))
            }
            Box(Modifier.width(6.dp))
            BrowserIconBtn(Icons.Filled.Close, "Tutup browser", true) { YtUi.setMode(ctx, false) }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// JENDELA MIXJOS (naik dari bawah)
// ---------------------------------------------------------------------------------------------------------------------

/** Tombol kecil di kepala jendela (TEMA / SKIN / RESET): bentuk dan warna sama dengan tombol strip navigasi. */
@Composable
private fun SheetBtn(label: String?, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier, desc: String? = null) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = PanelColor, contentColor = Color.White),
        shape = BtnShape,
        contentPadding = PaddingValues(horizontal = if (label != null) 10.dp else 0.dp),
        modifier = modifier.height(34.dp)
    ) {
        if (icon != null) Icon(icon, desc ?: label, modifier = Modifier.size(18.dp))
        if (label != null) Text(label, fontWeight = FontWeight.SemiBold, fontSize = AppTextSize, maxLines = 1)
    }
}

/**
 * Jendela setelan yang naik dari bawah. Dipasang di atas browser penuh; hanya ada di komposisi selama [MixjosUi.sheetOpen].
 * Animasi: naik dengan percepatan halus, ditutup dengan tarikan ke bawah / ketuk area gelap / Kembali.
 */
@Composable
fun MixjosSheet(
    ui: SkinUiState,
    bridge: MixerBridge,
    onSysReverbToggle: () -> Unit,
    onTheme: () -> Unit,
    onSkin: () -> Unit,
    onResetAudio: () -> Unit
) {
    val scope = rememberCoroutineScope()
    // 1f = tersembunyi di bawah layar, 0f = tampil penuh.
    val hidden = remember { Animatable(1f) }
    var closing by remember { mutableStateOf(false) }

    fun close() {
        if (closing) return
        closing = true
        scope.launch {
            // PENTING: bila animasi tutup disela (mis. kepala ditarik / disentuh saat YouTube masih memuat), animateTo melempar
            // CancellationException dan baris setelahnya tidak jalan. Tanpa finally, [closing] tertinggal true selamanya ->
            // tombol X, area gelap, dan tombol Kembali semua mati (jendela macet). Maka [closing] SELALU dikembalikan.
            try {
                hidden.animateTo(1f, tween(230, easing = FastOutLinearInEasing))
                MixjosUi.sheetOpen = false
            } finally {
                closing = false
            }
        }
    }

    // Isi jendela (skin + CHANNEL + KOMPRESOR + EQUALIZER 31 BAND + FX) BERAT disusun. Bila disusun di frame pertama, thread utama
    // tertahan lama dan jendelanya tidak tampak naik (terasa "tidak mau muncul", apalagi saat YouTube baru dimuat).
    // Maka kerangka jendela (area gelap + kepala) muncul DULU dan naik dengan mulus; isinya disusun setelah animasi naik selesai.
    var bodyReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Bila animasi naik disela sentuhan / tarikan (snapTo membatalkannya), baris setelahnya tidak jalan dan isi jendela
        // tertahan di "Memuat..." selamanya. finally memastikan isi tetap disusun.
        try {
            hidden.animateTo(0f, tween(340, easing = FastOutSlowInEasing))
        } finally {
            bodyReady = true
        }
    }
    BackHandler(enabled = true) { close() }

    // Semua bagian (termasuk CHANNEL) tampil sekaligus: halaman YouTube mengukur level channel selama jendela terbuka.
    DisposableEffect(bodyReady) {
        if (bodyReady) ChUi.setMetering(true)
        onDispose { ChUi.setMetering(false) }
    }

    val cfg = LocalConfiguration.current
    val frac = if (cfg.screenHeightDp < 520) 0.9f else 0.8f

    Box(Modifier.fillMaxSize()) {
        // Area gelap: makin gelap saat jendela naik; ketuk = tutup.
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black.copy(alpha = 0.55f * (1f - hidden.value))) }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() }
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(frac)
                .graphicsLayer { translationY = size.height * hidden.value }
                .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                .background(BgColor)
                // Ketukan di area kosong jendela tidak boleh tembus ke area gelap (yang akan menutupnya).
                .pointerInput(Unit) { detectTapGestures { } }
        ) {
            // ---- Kepala: pegangan tarik + judul + TEMA / SKIN / RESET ----
            var dragging by remember { mutableStateOf(false) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(CtrlPanelColor)
                    .pointerInput(Unit) {
                        // Tarik kepala ke bawah = tutup; lepas sebelum separuh jalan = kembali naik.
                        detectVerticalDragGestures(
                            onDragStart = { dragging = true },
                            onDragEnd = {
                                dragging = false
                                if (hidden.value > 0.25f) close()
                                else scope.launch { hidden.animateTo(0f, spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)) }
                            },
                            onDragCancel = {
                                dragging = false
                                scope.launch { hidden.animateTo(0f, tween(180)) }
                            },
                            onVerticalDrag = { change, dy ->
                                change.consume()
                                // jarak tarikan -> pecahan tinggi jendela (tinggi jendela = frac x tinggi layar)
                                val panelPx = (cfg.screenHeightDp * frac * density).coerceAtLeast(1f)
                                scope.launch { hidden.snapTo((hidden.value + dy / panelPx).coerceIn(0f, 1f)) }
                            }
                        )
                    }
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(width = 44.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(if (dragging) ThemeState.accentColor else TextDim))
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("MIXJOS", color = ThemeState.accentColor, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    SheetBtn("TEMA", null, onTheme)
                    SheetBtn("SKIN", null, onSkin)
                    SheetBtn(null, Icons.Filled.RestartAlt, onResetAudio, Modifier.width(40.dp), "Reset audio")
                    SheetBtn(null, Icons.Filled.Close, { close() }, Modifier.width(40.dp), "Tutup")
                }
            }

            // ---- Isi: satu halaman digulir (MIXER + CHANNEL + KOMPRESOR + EQUALIZER + FX) ----
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (bodyReady) {
                    MixAllPage(
                        ui = ui,
                        bridge = bridge,
                        onSysReverbToggle = onSysReverbToggle,
                        modifier = Modifier.fillMaxSize(),
                        showMedia = false,
                        drawBackground = false
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Memuat...", color = TextDim, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
