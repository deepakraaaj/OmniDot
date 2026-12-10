package com.omnidot.lockwords

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.omnidot.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Typefaces for the watermark, loaded once per process. A bundled font that fails to load (or a render with no
 * [Context], as in unit tests) falls back to sans-serif-black (sans-serif-medium for the daily line). Variable fonts get their axes from [variationFor],
 * which the caller sets on the Paint (Paint.setFontVariationSettings works from API 26).
 */
object WatermarkTypefaces {
    private val cache = ConcurrentHashMap<Int, Typeface>()

    private fun fallback(): Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)

    fun get(context: Context?, font: WatermarkFont): Typeface = when (font) {
        WatermarkFont.BOLD, WatermarkFont.CLEAN -> loaded(context, R.font.inter, fallback())
        WatermarkFont.CLASSIC -> loaded(context, R.font.newsreader, fallback())
        WatermarkFont.MONO -> loaded(context, R.font.jetbrains_mono, fallback())
        WatermarkFont.ROUNDED -> loaded(context, R.font.nunito, fallback())
        WatermarkFont.POSTER -> loaded(context, R.font.bebas_neue, fallback())
        WatermarkFont.ELEGANT -> loaded(context, R.font.playfair_display, fallback())
        WatermarkFont.HANDWRITTEN -> loaded(context, R.font.caveat, fallback())
    }

    /** The daily line's face; falls back to sans-serif-medium. */
    fun get(context: Context?, font: LineFont): Typeface = loaded(
        context,
        when (font) {
            LineFont.CLEAN -> R.font.inter
            LineFont.CLASSIC -> R.font.newsreader
            LineFont.MONO -> R.font.jetbrains_mono
        },
        Typeface.create("sans-serif-medium", Typeface.NORMAL),
    )

    // Cached only on success, so a missing Context never pins the fallback.
    private fun loaded(context: Context?, res: Int, fallback: Typeface): Typeface {
        cache[res]?.let { return it }
        val face = context?.let { runCatching { ResourcesCompat.getFont(it, res) }.getOrNull() } ?: return fallback
        return cache.getOrPut(res) { face }
    }
}
