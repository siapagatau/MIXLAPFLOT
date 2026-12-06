package com.kendang.realpads

import kotlin.math.abs

// ---------------------------------------------------------------------------------------------------------------------
// DRAW-TO-EQ - gambar kurva EQ 31 band dengan satu sapuan jari.
//
// SATU logika bersama untuk SEMUA tampilan (klasik, semua skin equalizer, layar utama & floating). Dipisah menjadi:
//   1. pemetaan sentuhan -> (band, nilai)   : [EqDrawGeometry] (diisi per tampilan) + [EqDrawSession] (interpolasi antar band)
//   2. data gain                            : TETAP di Eq31Ui (tidak ada salinan / mesin audio baru), ditulis lewat Eq31Ui.setBands
//   3. komponen visual                      : tidak disentuh (klasik: EqualizerPanel, skin: SkinRenderer/SkinHost)
//   4. gestur & koordinat area aktif        : tiap tampilan membangun geometri dari layout AKTIF-nya (koordinat lokal, bukan layar absolut)
//
// Aturan umum:
//   - hanya sentuhan yang DIMULAI di dalam area EQ (satu sisi, L atau R) yang diambil; di luar itu gestur bawaan tidak disentuh
//   - ukuran layout berubah (rotasi / ganti skin) di tengah gambar -> sesi dibatalkan dengan aman, nilai gain TIDAK berubah
//   - ketuk dua kali di area EQ = sisi itu kembali flat (0 dB)
// ---------------------------------------------------------------------------------------------------------------------

/** Geometri satu sisi (L atau R) area EQ aktif, dalam koordinat lokal komponen. */
interface EqDrawGeometry {
    /** Sentuhan di (x, y) berada di dalam area interaksi EQ sisi ini? */
    fun contains(x: Float, y: Float): Boolean

    /** Band 0..30 yang ditunjuk posisi (x, y); di luar area dijepit ke band terdekat. */
    fun bandAt(x: Float, y: Float): Int

    /** Nilai knob 0..1 pada band tersebut untuk posisi (x, y) (bawah = 0 = -12 dB, atas = 1 = +12 dB). */
    fun valueAt(band: Int, x: Float, y: Float): Float
}

/**
 * Satu sesi gambar (satu jari). Tiap gerakan: tentukan band + nilai, dan bila jari melompati beberapa band sekaligus
 * (sapuan cepat) band di antaranya diisi dengan interpolasi linear -> kurva tidak bolong. Hasilnya dikirim sebagai SATU batch
 * ([apply]) supaya penyimpanan & penerapan ke efek audio hanya sekali per gerakan.
 */
class EqDrawSession(private val geom: EqDrawGeometry, private val apply: (Map<Int, Float>) -> Unit) {
    private var lastBand = -1
    private var lastValue = 0f
    private val sent = FloatArray(Eq31.BANDS) { -1f }

    /** Band yang terakhir disentuh (untuk highlight), -1 bila belum ada. */
    val activeBand: Int get() = lastBand

    fun move(x: Float, y: Float) {
        val band = geom.bandAt(x, y).coerceIn(0, Eq31.BANDS - 1)
        val v = geom.valueAt(band, x, y).coerceIn(0f, 1f)
        val out = LinkedHashMap<Int, Float>()
        if (lastBand < 0 || lastBand == band) {
            put(out, band, v)
        } else {
            val step = if (band > lastBand) 1 else -1
            val n = abs(band - lastBand)
            var k = lastBand + step
            var i = 1
            while (true) {
                put(out, k, lastValue + (v - lastValue) * (i / n.toFloat()))
                if (k == band) break
                k += step
                i++
            }
        }
        lastBand = band
        lastValue = v
        if (out.isNotEmpty()) apply(out)
    }

    private fun put(out: MutableMap<Int, Float>, band: Int, v: Float) {
        val x = v.coerceIn(0f, 1f)
        if (abs(sent[band] - x) > 0.002f) { sent[band] = x; out[band] = x }
    }
}

/** Deteksi ketuk dua kali. Panggil [onTap] hanya untuk ketukan bersih (jari tidak bergeser melewati touch slop). */
class EqDoubleTap(private val maxTapMs: Long = 250L, private val gapMs: Long = 350L) {
    private var lastUp = 0L

    fun onTap(downTime: Long, upTime: Long): Boolean {
        if (upTime - downTime > maxTapMs) { lastUp = 0L; return false }
        if (lastUp != 0L && downTime - lastUp < gapMs) { lastUp = 0L; return true }
        lastUp = upTime
        return false
    }

    fun clear() { lastUp = 0L }
}

/** Geometri tampilan klasik: [w] x [h] = area deretan 31 band; fader membentang dari [faderTop] ke [faderBottom] (koordinat lokal). */
class ClassicEqGeometry(
    private val w: Float, private val h: Float,
    faderTop: Float, faderBottom: Float, private val thumbPad: Float
) : EqDrawGeometry {
    private val top = if (faderBottom - faderTop > 2f * thumbPad + 1f) faderTop else 0f
    private val bottom = if (faderBottom - faderTop > 2f * thumbPad + 1f) faderBottom else h

    override fun contains(x: Float, y: Float) = x >= 0f && x <= w && y >= 0f && y <= h
    override fun bandAt(x: Float, y: Float) = if (w <= 0f) 0 else (x / w * Eq31.BANDS).toInt().coerceIn(0, Eq31.BANDS - 1)
    override fun valueAt(band: Int, x: Float, y: Float): Float {
        val span = (bottom - top - 2f * thumbPad).coerceAtLeast(1f)
        return (1f - (y - top - thumbPad) / span).coerceIn(0f, 1f)
    }
}
