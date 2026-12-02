package com.omnidot.alarm

import com.omnidot.goals.Goal
import java.time.LocalDate

object MorningGreeting {
    private const val CLOSING = "Take a slow breath. Today is yours."

    fun text(goals: List<Goal>, today: LocalDate): String {
        val todays = goals.filter { it.activeOn(today) }.sortedByDescending { it.tier.rank }
        if (todays.isEmpty()) return "Good morning. $CLOSING"
        val lines = todays.joinToString(" ") { "${it.title}." }
        return "Good morning. Today: $lines $CLOSING"
    }
}
