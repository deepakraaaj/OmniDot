package com.omnidot.vessel

object VesselOutlines {
    fun of(shape: VesselShape, variant: ProfileVariant = ProfileVariant.NEUTRAL): VesselOutline = when (shape) {
        VesselShape.CIRCLE -> CIRCLE
        VesselShape.PROFILE -> profile(variant)
        VesselShape.HEART -> HEART
        VesselShape.SUNRISE -> SUNRISE
        VesselShape.HANDS -> HANDS
        VesselShape.FOOTSTEPS -> FOOTSTEPS
        VesselShape.SEATED -> SEATED
        VesselShape.TARGET -> CIRCLE // drawn as rings by the painter; the circle sets its fit and halo
    }

    private const val K = 0.5523f

    private val CIRCLE = VesselOutline(
        body = listOf(
            PathCmd.Move(1f, .5f),
            PathCmd.Cubic(1f, .5f + .5f * K, .5f + .5f * K, 1f, .5f, 1f),
            PathCmd.Cubic(.5f - .5f * K, 1f, 0f, .5f + .5f * K, 0f, .5f),
            PathCmd.Cubic(0f, .5f - .5f * K, .5f - .5f * K, 0f, .5f, 0f),
            PathCmd.Cubic(.5f + .5f * K, 0f, 1f, .5f - .5f * K, 1f, .5f),
            PathCmd.Close,
        ),
        aspect = 1f,
    )

    // Profile paths in source units (SVG M/C/L/Z), all facing right. They share the face line
    // from the brow to the chin and the neck; only the crown and back of the head differ.
    private const val FACE =
        "C186 84 190 92 194 100C192 104 190 108 192 112C198 122 206 132 208 138C208 142 202 145 196 146" +
            "C198 150 199 153 196 156C198 159 199 163 195 166C191 169 190 172 192 177C194 186 190 194 180 197" +
            "C168 200 158 200 152 202C150 210 150 218 154 228Z"

    private const val MALE =
        "M60 232C66 218 72 206 74 196L54 190C64 182 60 168 54 150C46 124 44 96 52 74" +
            "C62 44 92 26 124 24C140 20 156 18 170 22C182 26 190 32 188 40C186 44 180 44 176 42C180 52 182 62 184 72" + FACE

    // Short rounded crown, no quiff.
    private const val NEUTRAL =
        "M60 232C66 218 72 206 74 196L54 190C64 182 60 168 54 150C46 124 44 96 52 74" +
            "C62 44 94 24 128 24C160 24 180 46 184 72" + FACE

    // Hair falling past the nape in a soft wave, a rounded bun on the upper back, a fringe at the brow.
    private const val FEMALE =
        "M70 232C62 220 58 210 60 198C46 190 38 172 40 152C42 132 42 112 46 96" +
            "C30 88 22 68 30 52C36 40 52 38 62 46C76 32 100 24 128 24C158 22 176 36 180 52C182 58 183 64 184 72" + FACE

    private const val EAR = "M112 112C100 112 98 130 104 142C108 150 116 148 116 142"

    private fun profile(variant: ProfileVariant): VesselOutline {
        val body = parse(
            when (variant) {
                ProfileVariant.MALE -> MALE
                ProfileVariant.FEMALE -> FEMALE
                ProfileVariant.NEUTRAL -> NEUTRAL
            },
        )
        return normalise(body, details = listOf(parse(EAR)))
    }

    // A slightly organic heart, a touch asymmetric so it feels drawn (100 x 92 units).
    private val HEART = normalise(
        parse(
            "M50 21.62C55 7.82 69 1.38 82 3.22C96.5 5.52 102.5 20.24 99.5 34.5C96 51.52 77 68.08 54.5 87.86" +
                "C52 90.62 48.5 90.9 46 88.14C23.5 68.08 3 51.52 0.5 34.04C-2 19.32 4.5 5.06 19 2.76" +
                "C32 0.74 45.5 7.82 50 21.62Z",
        ),
    )

    // The sun (radius 50 at 50,50) rising: the horizon at y 86 cuts its base flat, so it reads as a
    // sunrise even at 24 px. Rays fan over the upper half.
    private val SUNRISE = normalise(
        parse(
            "M84.7 86C99.38 71.85 104 50.2 96.37 31.29C88.74 12.38 70.39 0 50 0C29.61 0 11.26 12.38 3.63 31.29" +
                "C-4 50.2 0.62 71.85 15.3 86Z",
        ),
        rays = listOf(
            parse(
                "M-7 50L-14 50M-2.66 28.19L-6.36 26.66M9.69 9.69L4.75 4.75M28.19 -2.66L26.66 -6.36M50 -7L50 -14" +
                    "M71.81 -2.66L73.34 -6.36M90.31 9.69L95.25 4.75M102.66 28.19L106.36 26.66M107 50L114 50",
            ),
        ),
    )

    // Two cupped hands meeting at x 100: fingertips raised at each side, thumbs along the outside,
    // and a rim that dips between the hands. Palm edges, the seam and finger lines are details.
    private val HANDS = normalise(
        parse(
            "M100 72C70 72 44 58 36 58C35.65 45.2 29.84 46.42 29 58.58C28.64 41.78 22.66 44.43 21.8 60.39" +
                "C21.48 45.99 16.17 49.34 15.4 63.02C15.13 52.62 10.65 56.12 10 66L10.28 76C9.6 71 9.8 67 9.2 62" +
                "C8.6 56.5 3 56.5 2.2 62C-1 74 2 104 23.74 114C39.83 139.91 68.31 160 100 160" +
                "C131.69 160 160.17 139.91 176.26 114C198 104 201 74 197.8 62C197 56.5 191.4 56.5 190.8 62" +
                "C190.2 67 190.4 71 189.72 76L190 66C189.35 56.12 184.87 52.62 184.6 63.02" +
                "C183.83 49.34 178.52 45.99 178.2 60.39C177.34 44.43 171.36 41.78 171 58.58" +
                "C170.16 46.42 164.35 45.2 164 58C156 58 130 72 100 72Z",
        ),
        details = listOf(
            parse("M36 60C36 108 64 146 100 146M164 60C164 108 136 146 100 146M100 146L100 160"),
            parse(
                "M29 58.88L29.07 63.21L29.24 67.55L29.54 71.88L30.02 76.21L30.69 80.55L31.55 84.88" +
                    "M21.81 60.69L21.92 67.35L22.31 74.02L23.2 80.69L24.6 87.35L26.52 94.02L28.97 100.69" +
                    "M15.42 63.32L15.57 72.32L16.64 81.32L18.71 90.32L21.8 99.32L25.97 108.32L31.34 117.32",
            ),
            parse(
                "M171 58.88L170.93 63.21L170.76 67.55L170.46 71.88L169.98 76.21L169.31 80.55L168.45 84.88" +
                    "M178.19 60.69L178.08 67.35L177.69 74.02L176.8 80.69L175.4 87.35L173.48 94.02L171.03 100.69" +
                    "M184.58 63.32L184.43 72.32L183.36 81.32L181.29 90.32L178.2 99.32L174.03 108.32L168.66 117.32",
            ),
        ),
    )

    // A footprint: the sole and five toe ovals as separate subpaths. The toes sit above the sole,
    // so they fill last.
    private val FOOTSTEPS = normalise(
        parse(
            "M48 238C68 238 79 224 79 202C79 174 82 142 87 110C91 82 93 58 85 44C76 28 54 21 32 23" +
                "C14 25 6 44 8 68C10 94 27 118 29 148C31 176 18 190 20 208C22 228 32 238 48 238Z" +
                "M31.42 5.74C32.25 12.6 28.25 18.72 22.5 19.41C16.74 20.1 11.4 15.11 10.58 8.26" +
                "C9.75 1.4 13.75 -4.72 19.5 -5.41C25.26 -6.1 30.6 -1.11 31.42 5.74Z" +
                "M47.6 0C47.6 4.53 44.65 8.2 41 8.2C37.35 8.2 34.4 4.53 34.4 0C34.4 -4.53 37.35 -8.2 41 -8.2" +
                "C44.65 -8.2 47.6 -4.53 47.6 0Z" +
                "M61.98 4.48C61.66 8.44 58.73 11.44 55.42 11.18C52.12 10.91 49.7 7.48 50.02 3.52" +
                "C50.34 -0.44 53.27 -3.44 56.58 -3.18C59.88 -2.91 62.3 0.52 61.98 4.48Z" +
                "M74.31 13.97C73.68 17.44 70.79 19.83 67.85 19.3C64.92 18.76 63.05 15.51 63.69 12.03" +
                "C64.32 8.56 67.21 6.17 70.15 6.7C73.08 7.24 74.95 10.49 74.31 13.97Z" +
                "M84.59 26.42C83.67 29.37 80.88 31.13 78.35 30.35C75.81 29.57 74.5 26.54 75.41 23.58" +
                "C76.33 20.63 79.12 18.87 81.65 19.65C84.19 20.43 85.5 23.46 84.59 26.42Z",
        ),
    )

    // A calm seated figure, symmetric about x 100. The arms are soft inner contours.
    private val SEATED = normalise(
        parse(
            "M100 12C115 12 126 24 126 40C126 53 121 62 113 66C110 68 110 73 111 77C115 82 127 86 138 92" +
                "C150 99 157 110 157 125C157 142 160 154 165 165C170 174 177 182 184 190C193 199 194 214 184 222" +
                "C168 233 128 234 100 233C72 234 32 233 16 222C6 214 7 199 16 190C23 182 30 174 35 165" +
                "C40 154 43 142 43 125C43 110 50 99 62 92C73 86 85 82 89 77C90 73 90 68 87 66" +
                "C79 62 74 53 74 40C74 24 85 12 100 12Z",
        ),
        details = listOf(parse("M136 124C140 146 142 166 146 186M64 124C60 146 58 166 54 186")),
    )

    /** Scales to fit the unit box (tight on the flattened body), keeping aspect, centred. */
    private fun normalise(
        body: List<PathCmd>,
        details: List<List<PathCmd>> = emptyList(),
        rays: List<List<PathCmd>> = emptyList(),
    ): VesselOutline {
        val pts = body.flatten(24).flatten()
        val minX = pts.minOf { it.first }
        val maxX = pts.maxOf { it.first }
        val minY = pts.minOf { it.second }
        val maxY = pts.maxOf { it.second }
        val w = maxX - minX
        val h = maxY - minY
        val s = 1f / maxOf(w, h)
        val ox = (1f - w * s) / 2f
        val oy = (1f - h * s) / 2f
        fun tx(x: Float) = (x - minX) * s + ox
        fun ty(y: Float) = (y - minY) * s + oy
        fun map(c: PathCmd): PathCmd = when (c) {
            is PathCmd.Move -> PathCmd.Move(tx(c.x), ty(c.y))
            is PathCmd.Line -> PathCmd.Line(tx(c.x), ty(c.y))
            is PathCmd.Cubic -> PathCmd.Cubic(tx(c.x1), ty(c.y1), tx(c.x2), ty(c.y2), tx(c.x), ty(c.y))
            PathCmd.Close -> c
        }
        return VesselOutline(body.map(::map), w / h, details.map { d -> d.map(::map) }, rays.map { r -> r.map(::map) })
    }

    // Minimal absolute SVG path reader: M, L, C, Z. Anything else is a mistake in a path above.
    internal fun parse(d: String): List<PathCmd> {
        val out = mutableListOf<PathCmd>()
        val tokens = Regex("[A-Za-z]|-?[0-9.]+").findAll(d).map { it.value }.toList()
        var i = 0
        fun num(): Float {
            val t = tokens.getOrNull(i++) ?: error("path ends early: $d")
            return t.toFloatOrNull() ?: error("expected a number, got \"$t\" in: $d")
        }
        while (i < tokens.size) when (val t = tokens[i++]) {
            "M" -> out += PathCmd.Move(num(), num())
            "L" -> out += PathCmd.Line(num(), num())
            "C" -> out += PathCmd.Cubic(num(), num(), num(), num(), num(), num())
            "Z" -> out += PathCmd.Close
            else -> error("unexpected token \"$t\" in: $d")
        }
        return out
    }
}
