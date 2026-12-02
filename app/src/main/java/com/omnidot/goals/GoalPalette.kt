package com.omnidot.goals

object GoalPalette {
    val colors: List<Int> = listOf(
        0xFF6ED48A, 0xFF5FA8F0, 0xFFF2B84B, 0xFFB58CF0,
        0xFF4FD1C5, 0xFFF59BC8, 0xFFA3D977, 0xFFF0A46E,
    ).map { it.toInt() }

    /** Spoken names for [colors], in the same order. */
    val names: List<String> = listOf("Green", "Blue", "Amber", "Violet", "Teal", "Pink", "Lime", "Orange")

    /** The goal's chosen colour, or a palette colour picked by its list [index]. */
    fun colorOf(goal: Goal, index: Int): Int = goal.color ?: colors[Math.floorMod(index, colors.size)]

    /** First palette colour no goal uses; once all are taken, wraps by goal count. */
    fun nextFree(existing: List<Goal>): Int {
        val used = existing.mapNotNull { it.color }.toSet()
        return colors.firstOrNull { it !in used } ?: colors[existing.size % colors.size]
    }
}
