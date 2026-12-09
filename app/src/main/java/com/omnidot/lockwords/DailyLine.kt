package com.omnidot.lockwords

import java.time.LocalDate
import java.util.Random

object DailyLine {
    private const val SEED = 0x0D07L

    private val builtInOrder: IntArray by lazy { shuffled(BuiltInLines.all.size) }

    /**
     * Today's line: a line pinned to [date] (first in list order), else a weekday pin for
     * today (rotating weekly), else an unpinned line (rotating daily), else a built-in quote.
     */
    fun pick(lines: List<LockLine>, date: LocalDate, builtIn: List<Quote> = BuiltInLines.all): Quote? {
        val usable = lines.filter { LockLine.clean(it.text).isNotBlank() }
        val epochDay = date.toEpochDay()

        usable.firstOrNull { (it.pin as? LinePin.OnDate)?.date == date }?.let { return it.quote() }

        val weekday = usable.filter { (it.pin as? LinePin.Weekdays)?.days?.contains(date.dayOfWeek) == true }
        if (weekday.isNotEmpty()) return weekday[Math.floorMod(epochDay / 7, weekday.size.toLong()).toInt()].quote()

        val any = usable.filter { it.pin == LinePin.Any }
        if (any.isNotEmpty()) return any[Math.floorMod(epochDay, any.size.toLong()).toInt()].quote()

        if (builtIn.isEmpty()) return null
        val order = if (builtIn.size == builtInOrder.size) builtInOrder else shuffled(builtIn.size)
        return builtIn[order[Math.floorMod(epochDay, builtIn.size.toLong()).toInt()]]
    }

    private fun LockLine.quote() = Quote(LockLine.clean(text), null)

    /** Fisher–Yates over 0 until [size], seeded with [SEED] so the order never changes. */
    private fun shuffled(size: Int): IntArray {
        val order = IntArray(size) { it }
        val random = Random(SEED)
        for (i in size - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            val t = order[i]; order[i] = order[j]; order[j] = t
        }
        return order
    }
}
