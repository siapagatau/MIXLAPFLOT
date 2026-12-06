package com.kendang.realpads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kendang.realpads.skin.MixerBridge
import com.kendang.realpads.skin.SkinUiState

// ---------------------------------------------------------------------------------------------------------------------
// PANEL MIXER TUNGGAL. Layar utama DAN panel floating memanggil MixerGrid() yang sama -> kartu, urutan, warna, ukuran
// huruf, dan perilaku sentuh IDENTIK. Satu-satunya perbedaan: susunan menyesuaikan bentuk ruang yang tersedia
//   - LEBAR (layar utama landscape / floating dilebarkan): dua bagian berdampingan, semua muat tanpa gulir.
//   - TEGAK (floating sempit): dua bagian ditumpuk, 3 knob per baris, digulir ke bawah.
// Bagian ketiga REVERB AUDIO (SysReverbPanel.kt) memakai komponen yang sama: pita di bawah (lebar) / kartu bertumpuk (tegak).
// REVERB AUDIO hanya tampil di mode biasa (TIDAK di floating) dan hanya saat mode YOUTUBE (in-app) nyala.
// KONSISTEN: semua kotak knob sama besar (lebar satu kolom dihitung dari lebar layar, tinggi KNOB_ROW_DP) dan gambar knob selalu
// KNOB_DIAL_DP (MixerTiles.kt), jadi tidak ada kartu yang knob / kotaknya lebih besar atau lebih kecil dari yang lain.
// Bagian keempat (mode equalizer) = EQUALIZER 31 BAND (EqualizerPanel.kt), selalu paling bawah, menyatu dalam gulir yang sama.
// Isi kartu diambil dari MixGroups (MainActivity.kt) -> menambah kontrol baru cukup di sana, kedua tampilan ikut.
//
// Peta kolom (satu kolom = satu knob):
//   LEBAR  MIKROFON (8 kolom): [MIC 2][REVERB 6]  /  [ECHO 3][EQ MIC 3][LEVEL 2]      EQUALIZER AUDIO (3 kolom): [GAIN SUB LOW] / [MID HIGH OUT]
//   TEGAK  MIKROFON (3 kolom): [MIC 2][LEVEL 1] / [REVERB 3+3] / [ECHO 3] / [EQ MIC 3]  EQUALIZER AUDIO (3 kolom): sama dengan LEBAR
// ---------------------------------------------------------------------------------------------------------------------

internal const val KNOB_ROW_DP = 84        // tinggi SATU baris knob = tinggi SEMUA kotak knob (susunan lebar maupun tegak)
private const val WIDE_MIN_WIDTH_DP = 720 // lebih sempit dari ini -> susunan tegak (kolom knob lebih dari 56 dp, label muat)

// ---- GRID KNOB: satu kolom = satu kotak knob, lebarnya SAMA di semua kartu (MIC, REVERB, ECHO, EQ, REVERB AUDIO, ...) ----
internal const val CARD_PAD_DP = 4         // padding dalam kartu (GroupCard)
internal const val TILE_GAP_DP = 4         // jarak antar kotak knob dalam satu kartu
internal const val CARD_GAP_DP = 6         // jarak antar kartu
internal const val SEC_PAD_DP = 5          // padding dalam bagian besar (MixSection)
private const val MAX_COL_DP = 100         // lebar kolom maksimum (layar sangat lebar tidak membuat kotak melar)

/** Lebar kartu berisi [cols] kolom knob, bila satu kolom selebar [col]. */
internal fun cardW(cols: Int, col: Dp): Dp = col * cols + ((cols - 1) * TILE_GAP_DP + 2 * CARD_PAD_DP).dp

/** Tinggi satu bagian besar susunan lebar: pita judul 30 + padding 10 + dua kartu satu-baris + jarak 5. */
internal val WIDE_SECTION_H: Dp = (30 + 2 * SEC_PAD_DP + 5 + 2 * (8 + 30 + 4 + KNOB_ROW_DP)).dp

/** Susunan lebar = 11 kolom: MIKROFON (8) + EQUALIZER AUDIO (3), ditambah jarak/padding tetap 88 dp. */
private fun wideCol(avail: Dp): Dp = ((avail - 88.dp) / 11).coerceIn(48.dp, MAX_COL_DP.dp)

/** Susunan tegak = 3 kolom dalam satu bagian besar. */
internal fun narrowCol(avail: Dp): Dp = ((avail - 26.dp) / 3).coerceAtLeast(40.dp)

private fun groupOf(toggleFn: String): MixGroup = MixGroups.first { it.toggleFn == toggleFn }

// tinggi kartu = padding 8 + judul 30 + jarak 4 + baris knob (+ jarak antar baris 4)
internal fun cardHeight(rows: Int): Dp = (8 + 30 + 4 + rows * KNOB_ROW_DP + (rows - 1) * 4).dp

@Composable
private fun MixKnob(k: MixControl, groupOn: Boolean, ui: SkinUiState, bridge: MixerBridge, opacity: Float, modifier: Modifier) {
    val v = ui.values[k.fn] ?: 0f
    KnobTile(
        k.label, v, formatMixValue(k.fn, v), opacity, modifier,
        bipolar = k.bipolar,
        dim = !groupOn,
        onReset = { bridge.resetValues(listOf(k.fn)) }
    ) { bridge.setValue(k.fn, it) }
}

/** Kartu satu kelompok dengan saklar ON/OFF sendiri. perRow = jumlah knob per baris (lebih banyak dari itu -> baris baru). */
@Composable
private fun MixGroupCard(
    g: MixGroup,
    ui: SkinUiState,
    bridge: MixerBridge,
    opacity: Float,
    modifier: Modifier,
    perRow: Int = g.controls.size
) {
    val on = ui.toggles[g.toggleFn] == true
    GroupCard(g.title, on, { bridge.setToggle(g.toggleFn, !on) }, opacity, modifier) {
        for (row in g.controls.chunked(perRow)) {
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (k in row) MixKnob(k, on, ui, bridge, opacity, Modifier.weight(1f).fillMaxHeight())
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Kartu meter level mic (tanpa saklar). */
@Composable
private fun LevelCard(ui: SkinUiState, opacity: Float, modifier: Modifier) {
    GroupCard("LEVEL", false, null, opacity, modifier) {
        MeterTile("", { ui.meters["meter.mic"] ?: 0f }, opacity, Modifier.weight(1f).fillMaxWidth())
    }
}

/**
 * Isi bagian EQUALIZER AUDIO: knob 3 per baris, sisa kotak kosong diisi meter OUT. Tinggi tiap baris = KNOB_ROW_DP dan diberi
 * padding sisi yang sama dengan kartu, jadi kotaknya PERSIS sama dengan kotak knob di kartu lain.
 */
@Composable
private fun ColumnScope.EqAudioRows(ui: SkinUiState, bridge: MixerBridge, opacity: Float) {
    val audio = groupOf("eqaudio.toggle")
    val audioOn = ui.toggles[audio.toggleFn] == true
    for (chunk in audio.controls.chunked(3)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = CARD_PAD_DP.dp).height(KNOB_ROW_DP.dp),
            horizontalArrangement = Arrangement.spacedBy(TILE_GAP_DP.dp)
        ) {
            for (k in chunk) MixKnob(k, audioOn, ui, bridge, opacity, Modifier.weight(1f).fillMaxHeight())
            if (chunk.size < 3) {
                MeterTile("OUT", { ui.meters["meter.output"] ?: 0f }, opacity, Modifier.weight((3 - chunk.size).toFloat()).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun MixerWide(ui: SkinUiState, bridge: MixerBridge, opacity: Float, col: Dp, modifier: Modifier) {
    val audio = groupOf("eqaudio.toggle")
    val audioOn = ui.toggles[audio.toggleFn] == true
    val mic2 = cardW(2, col)
    val rev6 = cardW(6, col)
    val card3 = cardW(3, col)
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(CARD_GAP_DP.dp)) {
        MixSection(
            "MIKROFON", false, null, opacity,
            Modifier.width(mic2 + rev6 + CARD_GAP_DP.dp + (2 * SEC_PAD_DP).dp).fillMaxHeight()
        ) {
            Row(Modifier.fillMaxWidth().height(cardHeight(1)), horizontalArrangement = Arrangement.spacedBy(CARD_GAP_DP.dp)) {
                MixGroupCard(groupOf("mic.toggle"), ui, bridge, opacity, Modifier.width(mic2).fillMaxHeight())
                MixGroupCard(groupOf("reverb.toggle"), ui, bridge, opacity, Modifier.width(rev6).fillMaxHeight())
            }
            Row(Modifier.fillMaxWidth().height(cardHeight(1)), horizontalArrangement = Arrangement.spacedBy(CARD_GAP_DP.dp)) {
                MixGroupCard(groupOf("echo.toggle"), ui, bridge, opacity, Modifier.width(card3).fillMaxHeight())
                MixGroupCard(groupOf("eqmic.toggle"), ui, bridge, opacity, Modifier.width(card3).fillMaxHeight())
                LevelCard(ui, opacity, Modifier.weight(1f).fillMaxHeight())
            }
        }
        MixSection(
            "EQUALIZER AUDIO",
            audioOn, { bridge.setToggle(audio.toggleFn, !audioOn) }, opacity,
            Modifier.width(col * 3 + ((2 * TILE_GAP_DP) + 2 * CARD_PAD_DP + 2 * SEC_PAD_DP).dp).fillMaxHeight()
        ) {
            Column(
                Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
            ) {
                EqAudioRows(ui, bridge, opacity)
            }
        }
    }
}

@Composable
private fun MixerNarrow(
    ui: SkinUiState, bridge: MixerBridge, opacity: Float, onSysReverbToggle: () -> Unit, scroll: ScrollState, modifier: Modifier,
    showStage: Boolean, stageEditable: Boolean, ytHost: String, col: Dp, showReverbAudio: Boolean,
    showMedia: Boolean, showExtras: Boolean, allExtras: Boolean
) {
    val audio = groupOf("eqaudio.toggle")
    val audioOn = ui.toggles[audio.toggleFn] == true
    Column(
        modifier = modifier.verticalScroll(scroll).ytAnchor(scroll),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // PANGGUNG + YOUTUBE (potret, di samping panggung). Jendela pemegang WebView ditentukan ytHost ("main" / "float").
        if (showMedia) AnchoredStageAndYoutube(scroll, ytHost, Modifier.fillMaxWidth(), showStage, stageEditable)
        // CHANNEL: strip per channel (fader + meter) SELALU di atas MIKROFON (halaman tunggal: selalu tampil; selain itu bila modenya nyala).
        if (showExtras && (allExtras || ChUi.mode)) ChannelSection(ui, bridge, opacity, onSysReverbToggle, Modifier.fillMaxWidth(), floating = ytHost == YtHost.FLOAT)
        MixSection("MIKROFON", false, null, opacity, Modifier.fillMaxWidth(), fill = false) {
            Row(Modifier.fillMaxWidth().height(cardHeight(1)), horizontalArrangement = Arrangement.spacedBy(CARD_GAP_DP.dp)) {
                MixGroupCard(groupOf("mic.toggle"), ui, bridge, opacity, Modifier.width(cardW(2, col)).fillMaxHeight())
                LevelCard(ui, opacity, Modifier.weight(1f).fillMaxHeight())
            }
            MixGroupCard(groupOf("reverb.toggle"), ui, bridge, opacity, Modifier.fillMaxWidth().height(cardHeight(2)), perRow = 3)
            MixGroupCard(groupOf("echo.toggle"), ui, bridge, opacity, Modifier.fillMaxWidth().height(cardHeight(1)))
            MixGroupCard(groupOf("eqmic.toggle"), ui, bridge, opacity, Modifier.fillMaxWidth().height(cardHeight(1)))
        }
        MixSection(
            "EQUALIZER AUDIO",
            audioOn, { bridge.setToggle(audio.toggleFn, !audioOn) }, opacity,
            Modifier.fillMaxWidth(), fill = false
        ) {
            EqAudioRows(ui, bridge, opacity)
        }
        // Mode equalizer: bagian EQUALIZER 31 BAND tepat di bawah (gulir ke bawah).
        // allExtras = halaman tunggal: KOMPRESOR, EQUALIZER, FX selalu tampil (tanpa menyalakan "mode" dulu); CHANNEL ada di atas MIKROFON.
        if (showExtras && (allExtras || CompUi.s.mode)) CompressorSection(ui, bridge, opacity, Modifier.fillMaxWidth())
        if (showExtras && (allExtras || Eq31Ui.s.mode)) EqualizerSection(ui, bridge, opacity, Modifier.fillMaxWidth())
        // REVERB AUDIO (hanya pemutar YouTube di app, bukan floating, saat mode YOUTUBE nyala): setelah EQUALIZER 31 BAND, sebelum FX.
        if (showReverbAudio) SysReverbNarrow(opacity, onSysReverbToggle, col, Modifier.fillMaxWidth())
        if (showExtras && (allExtras || FxUi.s.mode)) FxSection(opacity, Modifier.fillMaxWidth())
    }
}

/** Satu-satunya panel mixer: dipanggil layar utama (MainActivity) dan panel floating (FloatingBody). */
@Composable
fun MixerGrid(
    ui: SkinUiState,
    bridge: MixerBridge,
    hasBackgroundImage: Boolean,
    opacity: Float,
    modifier: Modifier = Modifier,
    onSysReverbToggle: () -> Unit = {},
    /** Dari pemanggil (layar utama) supaya tombol lompat ke EQUALIZER bisa menggulir panel ini. */
    scroll: ScrollState = rememberScrollState(),
    /** PANGGUNG (live stage) tampil di atas mixer bila modenya aktif. Panel floating mematikannya (false). */
    showStage: Boolean = true,
    /** false = panggung hanya tampil (floating). */
    stageEditable: Boolean = true,
    /** Jendela yang menampilkan YouTube: "main" (layar utama) atau "float" (panel floating). Panel floating WAJIB mengisi "float". */
    ytHost: String = YtHost.MAIN,
    /** false = panggung / pemutar YouTube TIDAK digambar di sini (panel MIXJOS di atas browser penuh). */
    showMedia: Boolean = true,
    /** false = bagian CHANNEL / KOMPRESOR / EQUALIZER / FX tidak ikut ditumpuk di bawah mixer (panel MIXJOS menampilkannya per tab). */
    showExtras: Boolean = true,
    /** true = CHANNEL / KOMPRESOR / EQUALIZER / FX SELALU tampil di bawah mixer (halaman tunggal), tidak bergantung pada "mode". */
    allExtras: Boolean = false
) {
    val ctx = LocalContext.current
    remember { Eq31Ui.ensureLoaded(ctx); CompUi.ensureLoaded(ctx); FxUi.ensureLoaded(ctx); StageUi.ensureLoaded(ctx); YtUi.ensureLoaded(ctx); ChUi.ensureLoaded(ctx) }
    // REVERB AUDIO bekerja di pemutar YouTube app ini, jadi bagiannya TIDAK tampil di floating, dan di mode biasa hanya saat mode YOUTUBE nyala.
    val showReverbAudio = ytHost != YtHost.FLOAT && YtUi.mode
    BoxWithConstraints(
        modifier = modifier
            .background(if (hasBackgroundImage) Color.Transparent else PadLineColor)
            .padding(6.dp)
    ) {
        val boxMaxWidth = this.maxWidth
        val boxMaxHeight = this.maxHeight
        val wide = boxMaxWidth >= WIDE_MIN_WIDTH_DP.dp && boxMaxWidth >= boxMaxHeight * 1.3f
        if (!wide) {
            MixerNarrow(
                ui, bridge, opacity, onSysReverbToggle, scroll, Modifier.fillMaxSize(), showStage, stageEditable, ytHost,
                narrowCol(boxMaxWidth), showReverbAudio, showMedia, showExtras, allExtras
            )
        } else {
            // MIKROFON + EQUALIZER AUDIO (tinggi tetap, kotak knob selalu sama besar); pita REVERB AUDIO tepat di bawahnya
            // (gulir ke bawah, hanya bila tampil), lalu (mode equalizer) bagian EQUALIZER 31 BAND.
            val col = wideCol(boxMaxWidth)
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(scroll).ytAnchor(scroll),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (showMedia) AnchoredStageAndYoutube(scroll, ytHost, Modifier.fillMaxWidth(), showStage, stageEditable)
                // CHANNEL selalu di atas MIKROFON.
                if (showExtras && (allExtras || ChUi.mode)) ChannelSection(ui, bridge, opacity, onSysReverbToggle, Modifier.fillMaxWidth(), floating = ytHost == YtHost.FLOAT)
                MixerWide(ui, bridge, opacity, col, Modifier.fillMaxWidth().height(WIDE_SECTION_H))
                if (showExtras && (allExtras || CompUi.s.mode)) CompressorSection(ui, bridge, opacity, Modifier.fillMaxWidth())
                if (showExtras && (allExtras || Eq31Ui.s.mode)) EqualizerSection(ui, bridge, opacity, Modifier.fillMaxWidth())
                if (showReverbAudio) SysReverbWide(opacity, onSysReverbToggle, col, Modifier.fillMaxWidth().height(WIDE_SECTION_H))
                if (showExtras && (allExtras || FxUi.s.mode)) FxSection(opacity, Modifier.fillMaxWidth())
            }
        }
    }
}
