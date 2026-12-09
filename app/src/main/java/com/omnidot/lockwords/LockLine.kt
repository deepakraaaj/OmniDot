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

        private val whitespace = Regex("\\s+")

        /** Collapses whitespace runs (newlines included) to one space, trims, and cuts to [MAX] without splitting a surrogate pair. */
        fun clean(raw: String): String {
            val cut = raw.replace(whitespace, " ").trim().take(MAX)
            return (if (cut.lastOrNull()?.isHighSurrogate() == true) cut.dropLast(1) else cut).trimEnd()
        }
    }
}
