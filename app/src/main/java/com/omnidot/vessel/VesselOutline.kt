package com.omnidot.vessel

/** Path command in a unit box: (0,0) top-left, (1,1) bottom-right. */
sealed interface PathCmd {
    data class Move(val x: Float, val y: Float) : PathCmd
    data class Line(val x: Float, val y: Float) : PathCmd
    data class Cubic(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val x: Float, val y: Float) : PathCmd
    data object Close : PathCmd
}

/**
 * The shape scaled to fit the unit box, keeping its aspect ratio, and centred.
 * [aspect] is width / height of the drawn shape. [details] are open strokes drawn only at large sizes.
 * [rays] are open strokes around the shape, drawn only at large sizes on a full day.
 */
data class VesselOutline(
    val body: List<PathCmd>,
    val aspect: Float,
    val details: List<List<PathCmd>> = emptyList(),
    val rays: List<List<PathCmd>> = emptyList(),
)

/** One polygon per subpath of [VesselOutline.body]. */
fun VesselOutline.polygon(stepsPerCurve: Int = 12): List<List<Pair<Float, Float>>> =
    body.flatten(stepsPerCurve)

internal fun List<PathCmd>.flatten(stepsPerCurve: Int): List<List<Pair<Float, Float>>> {
    val polys = mutableListOf<MutableList<Pair<Float, Float>>>()
    var cur: MutableList<Pair<Float, Float>>? = null
    var last = 0f to 0f
    for (c in this) when (c) {
        is PathCmd.Move -> {
            last = c.x to c.y
            cur = mutableListOf(last).also { polys += it }
        }
        is PathCmd.Line -> {
            last = c.x to c.y
            cur?.add(last)
        }
        is PathCmd.Cubic -> {
            val (x0, y0) = last
            for (i in 1..stepsPerCurve) {
                val t = i / stepsPerCurve.toFloat()
                val u = 1 - t
                val a = u * u * u
                val b = 3 * u * u * t
                val d = 3 * u * t * t
                val e = t * t * t
                cur?.add((a * x0 + b * c.x1 + d * c.x2 + e * c.x) to (a * y0 + b * c.y1 + d * c.y2 + e * c.y))
            }
            last = c.x to c.y
        }
        PathCmd.Close -> cur = null
    }
    return polys
}
