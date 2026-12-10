package com.omnidot.goals.reminder

import com.omnidot.goals.Goal

data class ReminderText(val title: String, val body: String?)

object ReminderCopy {
    fun of(pending: List<Goal>, streak: Int, anyDoneToday: Boolean): ReminderText {
        val single = pending.singleOrNull()?.let { "Did you do ${it.title} today?" }
        val list = pending.joinToString(" · ") { it.title }
        if (streak >= 2 && !anyDoneToday) {
            return ReminderText("Keep your $streak-day streak going", single ?: list)
        }
        return if (single != null) ReminderText(single, null)
        else ReminderText("${pending.size} goals to check in", list)
    }

    fun streakAlert(streak: Int) = ReminderText("Your $streak-day streak ends tonight", "One check-in keeps it going.")
}
