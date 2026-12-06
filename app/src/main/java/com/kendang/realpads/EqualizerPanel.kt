package com.kendang.realpads

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.IntSize
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kendang.realpads.skin.EqSkinManager
import com.kendang.realpads.skin.MixerBridge
import com.kendang.realpads.skin.SkinHost
import com.kendang.realpads.skin.SkinUiState
import com.kendang.realpads.skin.SkinZones
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------------------------------
// BAGIAN EQUALIZER 31 BAND - tampil MENYATU di bawah mixer saat "mode equalizer" aktif (layar utama & floating, klasik & skin).
//
// EqualizerSection memilih tampilan:
//   - skin equalizer aktif -> SkinHost (skin dari repo equalizer), tinggi = proporsi asli skin pada lebar yang tersedia
//     (tanpa celah dengan mixer di atasnya)
//   - selain itu           -> EqualizerClassic: dua kartu, L (atas) dan R (bawah), masing-masing knob GAIN + 31 slider band.
//                              Bila terlalu sempit (floating tegak) tiap kartu bisa digeser mendatar; slider tidak menciut di bawah 17dp.
// ---------------------------------------------------------------------------------------------------------------------

/** Tinggi bagian EQUALIZER klasik. */
internal const val EQ_SECTION_HEIGHT_DP = 400
private const val EQ_MIN_BAND_DP = 17

@Composable
fun EqualizerSection(
    ui: SkinUiState,
    bridge: MixerBridge,
    opacity: Float,
    modifier: Modifier = Modifier,
    /** Hanya floating: resolusi render skin (zoom) + penguncian sentuhan saat cubit. */
    renderScale: Float = 1f,
    onRenderScaleFailed: () -> Unit = {},
    inputLocked: () -> Boolean = { false },
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { EqSkinManager.ensureLoaded(ctx) }
    val st = EqSkinManager.state
    val failedReason = (st as? EqSkinManager.State.Failed)?.reason
    LaunchedEffect(failedReason) {
        if (failedReason != null) Toast.makeText(ctx, "Skin equalizer gagal dipakai: $failedReason", Toast.LENGTH_LONG).show()
    }
    val skin = (st as? EqSkinManager.State.Active)?.skin
    when {
        skin != null -> {
            val zone = SkinZones.fullZone(skin)
            val ratio = if (zone.h > 0f && zone.w > 0f) zone.w / zone.h else 2f
            SkinHost(
                skin = skin,
                actions = bridge,
                ui = ui,
                onFatal = { EqSkinManager.reportRenderFailure(it) },
                modifier = modifier.fillMaxWidth().aspectRatio(ratio),
                inputLocked = inputLocked,
                renderScale = renderScale,
                onRenderScaleFailed = onRenderScaleFailed
            )
        }
        st is EqSkinManager.State.Loading && EqSkinManager.selectedId(ctx) != EqSkinManager.CLASSIC_ID ->
            Box(modifier.fillMaxWidth().height(EQ_SECTION_HEIGHT_DP.dp).background(BgColor))
        else -> EqualizerClassic(ui, bridge, opacity, modifier.fillMaxWidth())
    }
}

@Composable
fun EqualizerClassic(ui: SkinUiState, bridge: MixerBridge, opacity: Float, modifier: Modifier = Modifier) {
    val on = ui.toggles[Eq31.TOGGLE] == true
    MixSection(
        "EQUALIZER 31 BAND",
        on, { bridge.setToggle(Eq31.TOGGLE, !on) }, opacity,
        modifier.height(EQ_SECTION_HEIGHT_DP.dp)
    ) {
        EqChannelCard("L  KIRI", Eq31.LEFT, on, ui, bridge, opacity, Modifier.weight(1f).fillMaxWidth())
        EqChannelCard("R  KANAN", Eq31.RIGHT, on, ui, bridge, opacity, Modifier.weight(1f).fillMaxWidth())
    }
}

/** Satu sisi (L atau R): knob GAIN di kiri, 31 slider band di kanan. */
@Composable
private fun EqChannelCard(
    title: String, side: Int, on: Boolean, ui: SkinUiState, bridge: MixerBridge, opacity: Float, modifier: Modifier
) {
    GroupCard(title, on, null, opacity, modifier) {
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val gfn = Eq31.gainFn(side)
            val gv = ui.values[gfn] ?: 0.5f
            KnobTile(
                "GAIN", gv, dbText(gv), opacity, Modifier.width(64.dp).fillMaxHeight(),
                bipolar = true, dim = !on, onReset = { bridge.resetValues(listOf(gfn)) }
            ) { bridge.setValue(gfn, it) }

            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                // Draw-to-EQ: 31 band SELALU muat selebar area (tanpa geser mendatar) -> seluruh frekuensi bisa disentuh/digambar.
                // Bila sempit (floating tegak) teks hanya ditampilkan tiap 3 band supaya tidak bertumpuk.
                val bandW: Dp = maxWidth / Eq31.BANDS
                val showAllText = bandW >= EQ_MIN_BAND_DP.dp
                val span = remember { FaderSpan() }
                var activeBand by remember { mutableStateOf(-1) }
                Row(Modifier.fillMaxSize().drawToEq(side, span) { activeBand = it }) {
                    for (i in 0 until Eq31.BANDS) {
                        val showText = showAllText || i % 3 == 0
                        EqBand(
                            label = if (showText) Eq31.LABELS[i] else "",
                            value = ui.values[Eq31.fn(side, i)] ?: 0.5f,
                            showValue = showText,
                            active = activeBand == i,
                            dim = !on,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onFaderPlaced = if (i == 0) ({ top, h -> span.top = top; span.height = h }) else null
                        )
                    }
                }
            }
        }
    }
}

private fun dbText(knob: Float): String {
    val d = Eq31.knobToDb(knob).roundToInt()
    return if (d > 0) "+$d dB" else "$d dB"
}

private fun dbShort(knob: Float): String {
    val d = Eq31.knobToDb(knob).roundToInt()
    return if (d > 0) "+$d" else "$d"
}

/** Satu band (tampilan saja): nilai dB di atas, fader tegak di tengah, frekuensi di bawah. Sentuhan ditangani [drawToEq] di induknya. */
@Composable
private fun EqBand(
    label: String,
    value: Float,
    showValue: Boolean,
    active: Boolean,
    dim: Boolean,
    modifier: Modifier,
    onFaderPlaced: ((top: Float, height: Float) -> Unit)?
) {
    Column(
        modifier = modifier.alpha(if (dim && !active) 0.55f else 1f).padding(horizontal = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            if (showValue) dbShort(value) else "",
            color = if (active) IndicatorGreen else TextDim,
            fontWeight = FontWeight.SemiBold, fontSize = 8.sp, maxLines = 1, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        BandFader(
            value, active,
            Modifier.weight(1f).fillMaxWidth().then(
                if (onFaderPlaced != null) Modifier.onGloballyPositioned { onFaderPlaced(it.positionInParent().y, it.size.height.toFloat()) }
                else Modifier
            )
        )
        Text(
            label,
            color = if (active) Color.White else PadTextColor,
            fontWeight = FontWeight.SemiBold, fontSize = 8.sp, maxLines = 1, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private val THUMB_H = 12.dp

/** Gambar fader tegak: jalur, tanda 0 dB, isi hijau dari tengah, kenop. Bawah = -12 dB, atas = +12 dB. */
@Composable
private fun BandFader(value: Float, active: Boolean, modifier: Modifier) {
    val v = value.coerceIn(0f, 1f)
    Canvas(modifier) {
        val th = THUMB_H.toPx()
        val top = th / 2f
        val bottom = size.height - th / 2f
        val cx = size.width / 2f
        val trackW = 3.dp.toPx()
        fun yOf(x: Float) = bottom - (bottom - top) * x
        val yMid = yOf(0.5f)
        val yVal = yOf(v)
        drawLine(PadLineColor, Offset(cx, top), Offset(cx, bottom), strokeWidth = trackW, cap = StrokeCap.Round)
        // tanda 0 dB
        drawLine(PanelColor, Offset(cx - 6.dp.toPx(), yMid), Offset(cx + 6.dp.toPx(), yMid), strokeWidth = 1.dp.toPx())
        // isi dari tengah ke nilai
        if (abs(yVal - yMid) > 0.5f) {
            drawLine(IndicatorGreen.copy(alpha = if (active) 1f else 0.85f), Offset(cx, yMid), Offset(cx, yVal), strokeWidth = trackW, cap = StrokeCap.Round)
        }
        // kenop
        val tw = minOf(size.width * 0.86f, 18.dp.toPx())
        val tl = Offset(cx - tw / 2f, yVal - th / 2f)
        drawRoundRect(
            Brush.verticalGradient(
                listOf(Color(0xFF8A8A8F), Color(0xFF39393C)),
                startY = tl.y, endY = tl.y + th
            ),
            tl, Size(tw, th), CornerRadius(2.dp.toPx())
        )
        drawLine(
            if (active) Color.White else IndicatorGreen,
            Offset(tl.x + 2.dp.toPx(), yVal), Offset(tl.x + tw - 2.dp.toPx(), yVal),
            strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round
        )
    }
}

/** Posisi vertikal fader (koordinat lokal baris band) - dipakai memetakan y sentuhan ke nilai. Diisi oleh band pertama. */
private class FaderSpan { var top = 0f; var height = 0f }

private class ClassicDraw(
    val size: IntSize, val session: EqDrawSession,
    val downX: Float, val downY: Float, val downTime: Long
) { var moved = false }

/**
 * DRAW-TO-EQ tampilan klasik (satu sisi): sapuan jari di area 31 band menggambar kurva - band ditentukan posisi mendatar,
 * nilainya posisi tegak. Menyentuh satu band lalu menggeser tegak = fader biasa. Ketuk dua kali = sisi ini flat.
 *
 * Hanya sentuhan yang DIMULAI di dalam area ini yang diambil (dan dikonsumsi -> halaman induk tidak ikut menggulir);
 * di luar area tidak ada yang berubah. Ukuran area berubah di tengah gambar (rotasi) -> sesi dibatalkan, nilai tetap.
 * Tiap jari punya sesi sendiri (multi-touch).
 */
@Composable
private fun Modifier.drawToEq(side: Int, span: FaderSpan, onActive: (Int) -> Unit): Modifier {
    val ctx: Context = LocalContext.current.applicationContext
    val latestActive by rememberUpdatedState(onActive)
    return this.pointerInput(side) {
        val sessions = HashMap<Long, ClassicDraw>()
        val ignored = HashSet<Long>()
        val taps = EqDoubleTap()
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                for (ch in ev.changes) {
                    val key = ch.id.value
                    if (key in ignored) {
                        if (!ch.pressed) ignored.remove(key)
                        ch.consume()
                        continue
                    }
                    val d = sessions[key]
                    if (d != null) {
                        if (d.size != size) {
                            sessions.remove(key)
                            if (ch.pressed) ignored.add(key)
                        } else if (!ch.pressed) {
                            sessions.remove(key)
                            if (!d.moved && taps.onTap(d.downTime, ch.uptimeMillis)) Eq31Ui.resetSide(ctx, side)
                        } else {
                            if (!d.moved && (ch.position - Offset(d.downX, d.downY)).getDistance() > viewConfiguration.touchSlop) {
                                d.moved = true
                                taps.clear()
                            }
                            d.session.move(ch.position.x, ch.position.y)
                            latestActive(d.session.activeBand)
                        }
                        ch.consume()
                        continue
                    }
                    if (ch.pressed && !ch.previousPressed &&
                        ch.position.x >= 0f && ch.position.y >= 0f && ch.position.x <= size.width && ch.position.y <= size.height
                    ) {
                        val geom = ClassicEqGeometry(
                            size.width.toFloat(), size.height.toFloat(),
                            span.top, span.top + span.height, THUMB_H.toPx() / 2f
                        )
                        val session = EqDrawSession(geom) { Eq31Ui.setBands(ctx, side, it) }
                        sessions[key] = ClassicDraw(size, session, ch.position.x, ch.position.y, ch.uptimeMillis)
                        session.move(ch.position.x, ch.position.y)
                        latestActive(session.activeBand)
                        ch.consume()
                    }
                }
                if (ev.changes.none { it.pressed }) {
                    sessions.clear(); ignored.clear()
                    latestActive(-1)
                }
            }
        }
    }
}
