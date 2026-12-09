package com.omnidot.lockwords

import java.time.DayOfWeek
import java.time.LocalDate

sealed interface LinePin {
    data object Any : LinePin
    data class Weekdays(val days: Set<DayOfWeek>) : LinePin
    data class OnDate(val date: LocalDate) : LinePin
}

data class LockLine(val id: String, val text: String, val pin: LinePin = LinePin.Any) {
    companion object {
        const val MAX = 90

        /** Collapses whitespace runs (newlines included) to one space, trims, and cuts to [MAX] without splitting a surrogate pair. */
        fun clean(raw: String): String = oneLine(raw, MAX)
    }
}

/** The lock screen watermark: one short line. */
object Watermark {
    const val MAX = 20

    /** Same rules as [LockLine.clean], cut to [MAX]. */
    fun clean(raw: String): String = oneLine(raw, MAX)
}

private val whitespace = Regex("\\s+")

private fun oneLine(raw: String, max: Int): String {
    val cut = raw.replace(whitespace, " ").trim().take(max)
    return (if (cut.lastOrNull()?.isHighSurrogate() == true) cut.dropLast(1) else cut).trimEnd()
}
