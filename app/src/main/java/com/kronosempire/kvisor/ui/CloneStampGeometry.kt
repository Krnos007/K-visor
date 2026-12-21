package com.kronosempire.kvisor.ui

import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

internal data class CloneStampSample(
    val sourceX: Int,
    val sourceY: Int,
    val targetX: Int,
    val targetY: Int
)

/**
 * Maps a normalized brush path to source/target pixel centers.
 * The first target point anchors the source offset; later samples preserve that offset.
 */
internal fun buildCloneStampSamples(
    sourceX: Float,
    sourceY: Float,
    targetPoints: List<Pair<Float, Float>>,
    imageWidth: Int,
    imageHeight: Int,
    brushRadiusPx: Float
): List<CloneStampSample> {
    if (targetPoints.isEmpty() || imageWidth <= 0 || imageHeight <= 0 || brushRadiusPx <= 0f) return emptyList()
    val first = targetPoints.first()
    // The feather has a fully opaque core through 78% of the radius;
    // 0.65-radius spacing keeps that core overlapping while reducing stamp count.
    val step = max(1f, brushRadiusPx * 0.65f)
    val result = ArrayList<CloneStampSample>()
    fun append(x: Float, y: Float) {
        val tx = x.coerceIn(0f, 1f)
        val ty = y.coerceIn(0f, 1f)
        val sx = (sourceX + (tx - first.first)).coerceIn(0f, 1f)
        val sy = (sourceY + (ty - first.second)).coerceIn(0f, 1f)
        val sample = CloneStampSample(
            (sx * imageWidth).roundToInt().coerceIn(0, imageWidth - 1),
            (sy * imageHeight).roundToInt().coerceIn(0, imageHeight - 1),
            (tx * imageWidth).roundToInt().coerceIn(0, imageWidth - 1),
            (ty * imageHeight).roundToInt().coerceIn(0, imageHeight - 1)
        )
        if (result.lastOrNull() != sample) result += sample
    }
    append(first.first, first.second)
    targetPoints.zipWithNext().forEach { (a, b) ->
        val dx = (b.first - a.first) * imageWidth
        val dy = (b.second - a.second) * imageHeight
        val distance = hypot(dx, dy)
        val segments = ceil(distance / step).toInt().coerceAtLeast(1)
        for (index in 1..segments) {
            val t = index.toFloat() / segments
            append(a.first + (b.first - a.first) * t, a.second + (b.second - a.second) * t)
        }
    }
    return result
}
