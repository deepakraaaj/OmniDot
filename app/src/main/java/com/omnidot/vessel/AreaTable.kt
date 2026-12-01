package com.omnidot.vessel

/**
 * Maps a fill fraction (by area) to the unit-box y of the fill line, so every goal fills the
 * same amount of shape rather than the same height.
 */
class AreaTable(outline: VesselOutline, private val rows: Int = 256) {
    private val width = FloatArray(rows)
    private val cum = FloatArray(rows + 1) // cum[i] = area of the bottom i rows

    init {
        val polys = outline.polygon()
        for (r in 0 until rows) width[r] = insideWidth(polys, (r + 0.5f) / rows)
        for (i in 0 until rows) cum[i + 1] = cum[i] + width[rows - 1 - i]
    }

    /** y of the fill line: levelY(0) is the bottom of the shape, levelY(1) the top. */
    fun levelY(fraction: Float): Float {
        val target = fraction.coerceIn(0f, 1f) * cum[rows]
        for (i in 0 until rows) {
            val w = width[rows - 1 - i]
            if (w > 0f && cum[i + 1] >= target) {
                val frac = ((target - cum[i]) / w).coerceIn(0f, 1f)
                return (rows - i - frac) / rows
            }
        }
        return 0f
    }

    /** The layers+1 y values from the bottom up for [layers] layers out of [of]. */
    fun boundaries(layers: Int, of: Int): List<Float> = (0..layers).map { levelY(it / of.toFloat()) }

    // Even-odd: sort the edge crossings of the scanline and sum alternate spans.
    private fun insideWidth(polys: List<List<Pair<Float, Float>>>, y: Float): Float {
        val xs = ArrayList<Float>()
        for (p in polys) for (i in p.indices) {
            val (ax, ay) = p[i]
            val (bx, by) = p[(i + 1) % p.size]
            if ((ay <= y) != (by <= y)) xs += ax + (y - ay) / (by - ay) * (bx - ax)
        }
        xs.sort()
        var w = 0f
        for (i in 0 until xs.size - 1 step 2) w += xs[i + 1] - xs[i]
        return w
    }
}
