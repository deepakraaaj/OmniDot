package com.omnidot.lockwords

enum class LineFont(val label: String) {
    CLEAN("Modern"), CLASSIC("Serif"), MONO("Mono");

    companion object {
        fun fromStored(value: String?): LineFont = entries.firstOrNull { it.name == value } ?: CLEAN
    }
}

enum class LineSize(val label: String, val scale: Float) {
    S("S", .85f), M("M", 1f), L("L", 1.2f);

    companion object {
        fun fromStored(value: String?): LineSize = entries.firstOrNull { it.name == value } ?: M
    }
}

/** Font variation settings for the daily line (Inter, Newsreader, JetBrains Mono); the attribution is lighter. */
fun variationFor(font: LineFont, attribution: Boolean = false): String {
    val wght = if (attribution) 400 else 500
    return when (font) {
        LineFont.CLEAN -> "'wght' $wght, 'opsz' 20"
        LineFont.CLASSIC -> "'wght' $wght, 'opsz' 24"
        LineFont.MONO -> "'wght' $wght"
    }
}
