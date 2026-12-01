package com.omnidot.vessel

object VesselOutlines {
    fun of(shape: VesselShape, variant: ProfileVariant = ProfileVariant.NEUTRAL): VesselOutline = when (shape) {
        VesselShape.PROFILE -> profile(variant)
        else -> CIRCLE // other shapes arrive in a later task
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
        return normalise(body, listOf(parse(EAR)))
    }

    /** Scales to fit the unit box (tight on the flattened body), keeping aspect, centred. */
    private fun normalise(body: List<PathCmd>, details: List<List<PathCmd>>): VesselOutline {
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
        return VesselOutline(body.map(::map), w / h, details.map { d -> d.map(::map) })
    }

    // Minimal absolute SVG path reader: M, L, C, Z.
    private fun parse(d: String): List<PathCmd> {
        val out = mutableListOf<PathCmd>()
        val tokens = Regex("[MLCZ]|-?[0-9.]+").findAll(d).map { it.value }.toList()
        var i = 0
        fun num() = tokens[i++].toFloat()
        while (i < tokens.size) when (tokens[i++]) {
            "M" -> out += PathCmd.Move(num(), num())
            "L" -> out += PathCmd.Line(num(), num())
            "C" -> out += PathCmd.Cubic(num(), num(), num(), num(), num(), num())
            "Z" -> out += PathCmd.Close
        }
        return out
    }
}
