package com.omnidot.lockwords

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class WatermarkFont(val label: String) {
    BOLD("Bold"), ROUNDED("Rounded"), POSTER("Poster"), ELEGANT("Elegant"), HANDWRITTEN("Handwritten"),
    CLEAN("Modern"), CLASSIC("Serif"), MONO("Mono");

    companion object {
        fun fromStored(value: String?): WatermarkFont = entries.firstOrNull { it.name == value } ?: BOLD
    }
}

/** [width] is the target width and [maxSize] the text-size cap, both as fractions of the screen width. */
enum class WatermarkSize(val label: String, val width: Float, val maxSize: Float) {
    S("S", .45f, .12f), M("M", .85f, .22f), L("L", .92f, .28f), FILL("Fill", .96f, .36f);

    companion object {
        fun fromStored(value: String?): WatermarkSize = entries.firstOrNull { it.name == value } ?: M
    }
}

enum class WatermarkColor(val label: String) {
    WHITE("White"), ACCENT("Accent"), TODAY("Today");

    companion object {
        fun fromStored(value: String?): WatermarkColor = entries.firstOrNull { it.name == value } ?: WHITE
    }
}

/** Font variation settings for the watermark Paint, or null when the font has no variable axes we set. */
fun variationFor(font: WatermarkFont): String? = when (font) {
    WatermarkFont.BOLD -> "'wght' 900, 'opsz' 32"
    WatermarkFont.ROUNDED -> "'wght' 900"
    WatermarkFont.ELEGANT -> "'wght' 800"
    WatermarkFont.HANDWRITTEN -> "'wght' 700"
    WatermarkFont.CLEAN -> "'wght' 600, 'opsz' 32"
    WatermarkFont.CLASSIC -> "'wght' 700, 'opsz' 72"
    WatermarkFont.MONO -> "'wght' 800"
    WatermarkFont.POSTER -> null
}

object WatermarkStyle {
    const val OPACITY_MIN = .06f
    const val OPACITY_MAX = .40f
    const val OPACITY_DEFAULT = .18f
    const val TILT_DEGREES = -12f

    fun clampOpacity(value: Float): Float = value.coerceIn(OPACITY_MIN, OPACITY_MAX)

    /**
     * Centre y of a text block of [blockHeight] placed at [fraction] of [top]..[bottom], kept inside that range.
     * A block taller than the range is centred in it.
     */
    fun placeY(top: Float, bottom: Float, fraction: Float, blockHeight: Float): Float {
        val range = bottom - top
        if (blockHeight >= range) return top + range / 2f
        return (top + range * fraction).coerceIn(top + blockHeight / 2f, bottom - blockHeight / 2f)
    }

    /** Bounding box of a [w] x [h] block turned by [TILT_DEGREES]. */
    fun tiltedBox(w: Float, h: Float): Pair<Float, Float> {
        val r = Math.toRadians(TILT_DEGREES.toDouble())
        val c = abs(cos(r)).toFloat()
        val s = abs(sin(r)).toFloat()
        return (w * c + h * s) to (w * s + h * c)
    }

    /**
     * Pixel centre for a block of [blockW] x [blockH] wanted at fraction [x], [y] of the screen, kept wholly inside
     * [margin] of the edges. A block larger than the space is centred on that axis.
     */
    fun placeCentre(x: Float, y: Float, blockW: Float, blockH: Float, width: Int, height: Int, margin: Float): Pair<Float, Float> =
        axis(x, blockW, width, margin) to axis(y, blockH, height, margin)

    private fun axis(fraction: Float, block: Float, extent: Int, margin: Float): Float {
        val low = margin + block / 2f
        val high = extent - margin - block / 2f
        return if (low > high) extent / 2f else (fraction * extent).coerceIn(low, high)
    }
}
