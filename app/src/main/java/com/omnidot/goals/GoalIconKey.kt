package com.omnidot.goals

/** Curated goal icons. Keys are stored by [name]; the vector for each lives in the UI layer. */
enum class GoalIconKey(val label: String) {
    RUN("Run"), WALK("Walk"), HIKE("Hike"), BIKE("Cycle"), SWIM("Swim"), GYM("Gym"), YOGA("Yoga"), MEDITATE("Meditate"),
    SLEEP("Sleep"), WATER("Water"), FOOD("Food"), COFFEE("Coffee"), BOOK("Read"), STUDY("Study"), WRITE("Write"),
    CODE("Code"), MUSIC("Music"), ART("Art"), SAVE_MONEY("Save money"), WORK("Work"), CALL("Call"), FAMILY("Family"),
    HEART("Heart"), SMILE("Smile"), CLEAN("Clean"), PLANT("Plant"), SUN("Sun"), MOON("Moon"), TARGET("Target"),
    STAR("Star"), TROPHY("Trophy"), MOUNTAIN("Mountain"), WAVES("Waves"), TIME("Time"), CALENDAR("Calendar"), HEALTH("Health");

    companion object {
        fun fromStored(value: String?): GoalIconKey? = entries.firstOrNull { it.name == value }

        fun defaultFor(tier: GoalTier): GoalIconKey = when (tier) {
            GoalTier.SMALL -> PLANT
            GoalTier.MEDIUM -> WAVES
            GoalTier.BIG -> MOUNTAIN
        }

        private val legacy: Map<String, GoalIconKey> = buildMap {
            fun map(key: GoalIconKey, vararg emojis: String) = emojis.forEach { put(it, key) }
            map(PLANT, "🌱", "🌿", "🌳", "🌲", "🪴", "🍃", "🌾")
            map(WAVES, "🌊")
            map(MOUNTAIN, "⛰", "🏔", "🗻")
            map(HEART, "🤍", "❤", "💜", "💙", "💚", "🧡", "💛", "🖤", "🤎", "💖", "💗", "💕", "💓")
            map(RUN, "🏃", "👟")
            map(WALK, "🚶", "👣")
            map(HIKE, "🥾", "🧗")
            map(BIKE, "🚴", "🚲")
            map(SWIM, "🏊", "🏊‍♂", "🏊‍♀")
            map(GYM, "💪", "🏋", "🏋️‍♂", "🏋️‍♀")
            map(YOGA, "🧘‍♀", "🧘‍♂")
            map(MEDITATE, "🧘", "🕉", "☮")
            map(SLEEP, "😴", "🛌", "💤", "🛏")
            map(WATER, "💧", "🚰", "🫗")
            map(FOOD, "🍎", "🍏", "🥗", "🍽", "🥦", "🥕", "🍌", "🍇", "🍓", "🥑", "🍳", "🍕", "🍔")
            map(COFFEE, "☕", "🍵", "🫖")
            map(BOOK, "📖", "📚", "📕", "📗", "📘", "📙")
            map(STUDY, "🎓", "🧠", "🏫")
            map(WRITE, "✍", "📝", "✏", "🖊", "🖋", "📓")
            map(CODE, "💻", "⌨", "🖥", "👨‍💻", "👩‍💻")
            map(MUSIC, "🎵", "🎶", "🎸", "🎹", "🎧", "🎤")
            map(ART, "🎨", "🖌", "🖼")
            map(SAVE_MONEY, "💰", "💵", "💸", "🪙", "🏦", "💳")
            map(WORK, "💼", "🏢")
            map(CALL, "📞", "☎", "📱")
            map(FAMILY, "👨‍👩‍👧", "👪", "👨‍👩‍👧‍👦", "👫", "🫶")
            map(SMILE, "😊", "🙂", "😀", "😄", "😁", "🥰", "😌")
            map(CLEAN, "🧹", "🧼", "🧽", "🧺", "🧴", "🚿", "🛁")
            map(SUN, "🌞", "☀", "🌅", "🌄", "🌤")
            map(MOON, "🌙", "🌛", "🌜", "🌝", "🌚", "🌑")
            map(TARGET, "🎯")
            map(STAR, "⭐", "🌟", "✨", "💫")
            map(TROPHY, "🏆", "🥇", "🏅", "🎖")
            map(TIME, "⏰", "⏱", "⏳", "⌛", "🕐")
            map(CALENDAR, "📅", "🗓", "📆")
            map(HEALTH, "🏥", "💊", "🩺", "🩹", "🫀")
        }

        /** Maps a legacy emoji to an icon; variation selectors and skin tones are ignored. Null when unknown. */
        fun fromLegacyEmoji(emoji: String): GoalIconKey? {
            val raw = emoji.trim()
            if (raw.isEmpty()) return null
            legacy[raw]?.let { return it }
            val cleaned = normalise(raw)
            legacy[cleaned]?.let { return it }
            // Fall back to the leading symbol, so "🏃🏽‍♂️" still finds 🏃.
            val first = String(Character.toChars(cleaned.ifEmpty { return null }.codePointAt(0)))
            return legacy[first]
        }

        private fun normalise(s: String): String {
            val out = StringBuilder()
            var i = 0
            while (i < s.length) {
                val cp = s.codePointAt(i)
                i += Character.charCount(cp)
                if (cp == 0xFE0F || cp == 0xFE0E || cp in 0x1F3FB..0x1F3FF) continue
                out.appendCodePoint(cp)
            }
            return out.toString().trim()
        }
    }
}

/** Stored icon, else the icon for the legacy emoji, else the tier default. */
fun resolveIcon(goal: Goal): GoalIconKey =
    GoalIconKey.fromStored(goal.icon) ?: GoalIconKey.fromLegacyEmoji(goal.emoji) ?: GoalIconKey.defaultFor(goal.tier)
