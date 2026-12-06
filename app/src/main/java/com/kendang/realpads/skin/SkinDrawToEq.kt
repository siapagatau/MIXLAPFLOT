package com.kendang.realpads.skin

import com.kendang.realpads.Eq31
import com.kendang.realpads.EqDrawGeometry
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Geometri Draw-to-EQ untuk skin equalizer. Dibangun dari layout AKTIF ([SkinLayout]) -> posisi & ukuran tiap fader sudah
 * dalam koordinat layar skin ini (tanpa angka absolut), jadi berlaku untuk semua skin, portrait maupun landscape.
 *
 * Satu sisi (L / R) dipakai hanya bila skin punya LENGKAP 31 slider band sisi itu yang sedang tampil. Skin tanpa itu
 * (mis. skin mixer biasa) tidak mendapat Draw-to-EQ sama sekali dan perilakunya tidak berubah.
 */
internal class SkinEqGeometry(
    private val centers: FloatArray,          // koordinat sumbu band (x atau y) tiap band 0..30
    private val axisX: Boolean,
    private val bounds: PxRect,
    private val controls: Array<SkinControl>,
    private val layout: SkinLayout
) : EqDrawGeometry {

    override fun contains(x: Float, y: Float) = bounds.contains(x, y)

    override fun bandAt(x: Float, y: Float): Int {
        val p = if (axisX) x else y
        var best = 0
        var bestD = Float.MAX_VALUE
        for (i in centers.indices) {
            val d = abs(centers[i] - p)
            if (d < bestD) { best = i; bestD = d }
        }
        return best
    }

    override fun valueAt(band: Int, x: Float, y: Float): Float =
        sliderValue(controls[band], layout, x, y) ?: 0.5f
}

internal object SkinEqDraw {
    /** Geometri sisi [Eq31.LEFT] / [Eq31.RIGHT]; null = skin ini tidak punya 31 slider sisi tersebut. */
    class Sides(val left: SkinEqGeometry?, val right: SkinEqGeometry?) {
        fun at(x: Float, y: Float): Pair<Int, SkinEqGeometry>? {
            left?.let { if (it.contains(x, y)) return Eq31.LEFT to it }
            right?.let { if (it.contains(x, y)) return Eq31.RIGHT to it }
            return null
        }
        val any: Boolean get() = left != null || right != null
    }

    fun build(skin: SkinDefinition, layout: SkinLayout): Sides? {
        val l = buildSide(skin, layout, Eq31.LEFT)
        val r = buildSide(skin, layout, Eq31.RIGHT)
        return if (l == null && r == null) null else Sides(l, r)
    }

    private fun buildSide(skin: SkinDefinition, layout: SkinLayout, side: Int): SkinEqGeometry? {
        val ctrls = arrayOfNulls<SkinControl>(Eq31.BANDS)
        val rects = arrayOfNulls<PxRect>(Eq31.BANDS)
        for (c in skin.controls) {
            if (c.type != ControlType.SLIDER || c.slider == null) continue
            val a = Eq31.parse(c.function) ?: continue
            if (a.side != side || a.band < 0) continue
            val r = layout.rectOf(c) ?: return null     // salah satu fader sedang tidak tampil -> sisi ini dilewati
            ctrls[a.band] = c
            rects[a.band] = r
        }
        if (ctrls.any { it == null }) return null
        val rs = rects.map { it!! }
        val cxs = rs.map { it.cx }
        val cys = rs.map { it.cy }
        val axisX = (cxs.max() - cxs.min()) >= (cys.max() - cys.min())
        val centers = FloatArray(Eq31.BANDS) { if (axisX) rs[it].cx else rs[it].cy }
        val pitch = (centers.max() - centers.min()) / (Eq31.BANDS - 1)
        if (pitch < 1f) return null
        var l = rs.minOf { it.l }; var t = rs.minOf { it.t }
        var rr = rs.maxOf { it.r }; var b = rs.maxOf { it.b }
        // lebarkan sepanjang sumbu band setengah jarak antar band -> tanpa celah di antara fader
        if (axisX) { l = min(l, centers.min() - pitch / 2f); rr = max(rr, centers.max() + pitch / 2f) }
        else { t = min(t, centers.min() - pitch / 2f); b = max(b, centers.max() + pitch / 2f) }
        return SkinEqGeometry(centers, axisX, PxRect(l, t, rr, b), Array(Eq31.BANDS) { ctrls[it]!! }, layout)
    }
}
