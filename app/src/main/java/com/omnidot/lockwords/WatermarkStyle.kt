package com.omnidot.lockwords

enum class WatermarkFont(val label: String) {
    BOLD("Bold"), ROUNDED("Rounded"), POSTER("Poster"), ELEGANT("Elegant"), HANDWRITTEN("Handwritten"),
    CLEAN("Clean"), CLASSIC("Classic"), MONO("Mono");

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

enum class WatermarkPlace(val label: String, val fraction: Float) {
    UPPER("Upper", .25f), CENTRE("Centre", .5f), LOWER("Lower", .75f);

    companion object {
        fun fromStored(value: String?): WatermarkPlace = entries.firstOrNull { it.name == value } ?: CENTRE
    }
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
}
