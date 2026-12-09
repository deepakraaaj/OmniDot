package com.omnidot.lockwords

enum class LineFont(val label: String) {
    CLEAN("Clean"), CLASSIC("Classic"), MONO("Mono");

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
