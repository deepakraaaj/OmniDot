package com.omnidot.lockwords

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.omnidot.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Typefaces for the watermark, loaded once per process. A bundled font that fails to load (or a render with no
 * [Context], as in unit tests) falls back to sans-serif-black. Variable fonts get their weight from [variation],
 * which the caller sets on the Paint (Paint.setFontVariationSettings works from API 26).
 */
object WatermarkTypefaces {
    private val cache = ConcurrentHashMap<WatermarkFont, Typeface>()

    private fun fallback(): Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)

    fun get(context: Context?, font: WatermarkFont): Typeface = when (font) {
        WatermarkFont.BOLD -> cache.getOrPut(font) { fallback() }
        WatermarkFont.CLEAN -> cache.getOrPut(font) { Typeface.create("sans-serif-medium", Typeface.NORMAL) }
        WatermarkFont.CLASSIC -> cache.getOrPut(font) { Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC) }
        WatermarkFont.MONO -> cache.getOrPut(font) { Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
        // Bundled fonts are cached only on success, so a missing Context never pins the fallback.
        WatermarkFont.ROUNDED -> loaded(context, font, R.font.nunito)
        WatermarkFont.POSTER -> loaded(context, font, R.font.bebas_neue)
        WatermarkFont.ELEGANT -> loaded(context, font, R.font.playfair_display)
        WatermarkFont.HANDWRITTEN -> loaded(context, font, R.font.caveat)
    }

    private fun loaded(context: Context?, font: WatermarkFont, res: Int): Typeface {
        cache[font]?.let { return it }
        val face = context?.let { runCatching { ResourcesCompat.getFont(it, res) }.getOrNull() } ?: return fallback()
        return cache.getOrPut(font) { face }
    }

    /** Font variation settings for the Paint, or null when the font has no weight axis. */
    fun variation(font: WatermarkFont): String? = when (font) {
        WatermarkFont.ROUNDED -> "'wght' 900"
        WatermarkFont.ELEGANT -> "'wght' 800"
        WatermarkFont.HANDWRITTEN -> "'wght' 700"
        else -> null
    }
}
