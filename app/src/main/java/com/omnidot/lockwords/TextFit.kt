package com.omnidot.lockwords

import java.util.Locale

data class LineFit(val size: Float, val maxLines: Int, val ellipsize: Boolean)

object TextFit {
    private val whitespace = Regex("\\s+")

    /** [heightAt] must include the attribution line when present. Null when even one line at [min] overflows [room]. */
    fun dailyLine(
        heightAt: (size: Float, maxLines: Int) -> Float,
        room: Float,
        start: Float,
        min: Float,
    ): LineFit? {
        var size = maxOf(start, min)
        while (size > min) {
            if (heightAt(size, 3) <= room) return LineFit(size, 3, false)
            size -= 1f
        }
        if (heightAt(min, 3) <= room) return LineFit(min, 3, false)
        if (heightAt(min, 2) <= room) return LineFit(min, 2, true)
        if (heightAt(min, 1) <= room) return LineFit(min, 1, true)
        return null
    }

    fun watermarkLines(text: String, maxLines: Int = 3): List<String> {
        val words = text.replace(whitespace, " ").trim().uppercase(Locale.ROOT).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val lines = minOf(maxLines, words.size).coerceAtLeast(1)
        val total = words.sumOf { it.length } + words.size - 1
        val target = (total + lines - 1) / lines
        val out = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            if (out.size == lines - 1) {
                out += words.drop(i).joinToString(" ")
                break
            }
            val line = StringBuilder(words[i++])
            // leave at least one word for each remaining line
            while (i < words.size && words.size - i > lines - 1 - out.size &&
                line.length + 1 + words[i].length <= target
            ) {
                line.append(' ').append(words[i++])
            }
            out += line.toString()
        }
        return out
    }

    /** [widthAt] returns the widest line's width at a size. Largest size with width <= [targetWidth], capped at [maxSize]. */
    fun watermarkSize(widthAt: (size: Float) -> Float, targetWidth: Float, maxSize: Float): Float {
        if (widthAt(maxSize) <= targetWidth) return maxSize
        var lo = 0f
        var hi = maxSize
        repeat(20) {
            val mid = (lo + hi) / 2f
            if (widthAt(mid) <= targetWidth) lo = mid else hi = mid
        }
        return lo
    }
}
