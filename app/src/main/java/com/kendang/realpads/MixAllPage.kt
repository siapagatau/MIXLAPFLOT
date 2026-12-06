package com.kendang.realpads

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.kendang.realpads.skin.MixerBridge
import com.kendang.realpads.skin.SkinHost
import com.kendang.realpads.skin.SkinManager
import com.kendang.realpads.skin.SkinUiState
import com.kendang.realpads.skin.SkinZones

/**
 * HALAMAN TUNGGAL: MIXER (skin aktif atau panel klasik) lalu CHANNEL, KOMPRESOR, EQUALIZER 31 band, FX - semuanya langsung
 * tampil, ditumpuk dalam SATU kolom yang digulir. Tidak ada tab / "kelas" yang harus dibuka satu per satu.
 * Dipakai layar utama (mode MIXER) dan jendela MIXJOS di atas browser YouTube, jadi tampilannya identik.
 *
 * Ukuran skin TETAP dan SERAGAM: skin mixer, kompresor, dan equalizer sama-sama selebar area (bagian dalam padding yang sama) dengan
 * tinggi mengikuti proporsi asli skin. Tidak ada pengaturan lebar dan tidak ada penyesuaian ke tinggi layar, jadi ukurannya tidak
 * berubah-ubah saat mode full layar / rotasi (sebelumnya hanya skin mixer yang menyusut ke tinggi layar, kompresor & equalizer tidak).
 *
 * @param showMedia true = panggung (bila PANGGUNG nyala) ikut tampil di atas mixer (hanya layar utama).
 * @param drawBackground true = gambar background tema digambar di belakang panel klasik.
 */
@Composable
fun MixAllPage(
    ui: SkinUiState,
    bridge: MixerBridge,
    onSysReverbToggle: () -> Unit,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    showMedia: Boolean = true,
    drawBackground: Boolean = true
) {
    val activeSkin = (SkinManager.state as? SkinManager.State.Active)?.skin
    val bgImage = BackgroundState.imageBitmap
    if (activeSkin != null) {
        BoxWithConstraints(modifier) {
            val zone = SkinZones.fullZone(activeSkin)
            val ratio = if (zone.h > 0f && zone.w > 0f) zone.w / zone.h else 1f
            val areaW = maxWidth   // dipegang di sini: di dalam Column, maxWidth BoxWithConstraints tidak boleh dipanggil langsung
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll).ytAnchor(scroll),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (showMedia) AnchoredStageAndYoutube(scroll, YtHost.MAIN, Modifier.fillMaxWidth())
                // Semua bagian dalam SATU kolom berpadding sama -> skin mixer, kompresor, dan equalizer persis selebar sama.
                Column(
                    Modifier.fillMaxWidth().padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // CHANNEL selalu di ATAS skin (bagian mikrofon), sama seperti tampilan klasik.
                    ChannelSection(ui, bridge, 1f, onSysReverbToggle, Modifier.fillMaxWidth())
                    // PROPORSI ASLI skin: selebar area, tinggi = lebar / rasio (sama dengan skin kompresor & equalizer).
                    SkinHost(
                        skin = activeSkin,
                        actions = bridge,
                        ui = ui,
                        onFatal = { SkinManager.reportRenderFailure(it) },
                        modifier = Modifier.fillMaxWidth().aspectRatio(ratio)
                    )
                    CompressorSection(ui, bridge, 1f, Modifier.fillMaxWidth())
                    EqualizerSection(ui, bridge, 1f, Modifier.fillMaxWidth())
                    // Urutan SAMA dengan tampilan klasik: ... EQUALIZER 31 BAND -> REVERB AUDIO (bila YouTube nyala) -> FX.
                    if (YtUi.mode) SysReverbNarrow(1f, onSysReverbToggle, narrowCol(areaW - 12.dp), Modifier.fillMaxWidth())
                    FxSection(1f, Modifier.fillMaxWidth())
                }
            }
        }
    } else {
        Box(modifier) {
            if (drawBackground && bgImage != null) {
                Image(
                    bitmap = bgImage,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = BackgroundState.opacity,
                    modifier = Modifier.matchParentSize()
                )
            }
            MixerGrid(
                ui = ui,
                bridge = bridge,
                hasBackgroundImage = bgImage != null,
                opacity = if (bgImage != null) BackgroundState.padOpacity else 1f,
                modifier = Modifier.fillMaxSize(),
                onSysReverbToggle = onSysReverbToggle,
                scroll = scroll,
                showMedia = showMedia,
                showExtras = true,
                allExtras = true
            )
        }
    }
}
