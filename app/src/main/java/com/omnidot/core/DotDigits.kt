package com.omnidot.core

/** 5x7 dot-matrix digits for the Nothing-style day count; '1' marks a lit dot. */
object DotDigits {
    const val COLUMNS = 5
    const val ROWS = 7

    private val glyphs = mapOf(
        '0' to listOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
        '1' to listOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
        '2' to listOf("01110", "10001", "00001", "00010", "00100", "01000", "11111"),
        '3' to listOf("11111", "00010", "00100", "00010", "00001", "10001", "01110"),
        '4' to listOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
        '5' to listOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
        '6' to listOf("00110", "01000", "10000", "11110", "10001", "10001", "01110"),
        '7' to listOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
        '8' to listOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
        '9' to listOf("01110", "10001", "10001", "01111", "00001", "00010", "01100"),
    )

    fun glyph(digit: Char): List<String> = glyphs.getValue(digit)

    /** Splits "80d left" into "80" and "d left" so only the number is drawn in dots. */
    fun splitLeadingNumber(text: String): Pair<String, String> {
        val digits = text.takeWhile(Char::isDigit)
        return digits to text.drop(digits.length)
    }

    /** Width of [number] in dot pitches: 5 per digit plus a 1-pitch gap between digits. */
    fun widthInPitches(number: String): Int = if (number.isEmpty()) 0 else number.length * (COLUMNS + 1) - 1
}
