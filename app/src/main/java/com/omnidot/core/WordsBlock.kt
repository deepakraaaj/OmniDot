package com.omnidot.core

import com.omnidot.data.OmniDotPreferences

/** The band kept free above the lock shortcuts for the daily line, as fractions of the screen height. */
object WordsBlock {
    /** The daily line ends above this. */
    const val SAFE_BOTTOM = .90f
    const val HEIGHT = .075f

    fun fraction(settings: OmniDotPreferences): Float = if (settings.dailyLineEnabled) HEIGHT else 0f
}
