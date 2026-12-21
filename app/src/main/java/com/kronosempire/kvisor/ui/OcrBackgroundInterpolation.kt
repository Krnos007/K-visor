package com.kronosempire.kvisor.ui

import kotlin.math.roundToInt

/** Coons-patch interpolation that matches all four sampled edges exactly. */
internal fun interpolateOcrBackgroundColor(
    top: Int,
    bottom: Int,
    left: Int,
    right: Int,
    topLeft: Int,
    topRight: Int,
    bottomLeft: Int,
    bottomRight: Int,
    x: Float,
    y: Float
): Int {
    val tx = x.coerceIn(0f, 1f)
    val ty = y.coerceIn(0f, 1f)
    fun channel(color: Int, shift: Int) = (color ushr shift) and 0xff
    fun interpolate(shift: Int): Int {
        val corner = channel(topLeft, shift) * (1f - tx) * (1f - ty) +
            channel(topRight, shift) * tx * (1f - ty) +
            channel(bottomLeft, shift) * (1f - tx) * ty +
            channel(bottomRight, shift) * tx * ty
        val value = channel(top, shift) * (1f - ty) +
            channel(bottom, shift) * ty +
            channel(left, shift) * (1f - tx) +
            channel(right, shift) * tx - corner
        return value.roundToInt().coerceIn(0, 255)
    }
    return (interpolate(24) shl 24) or (interpolate(16) shl 16) or
        (interpolate(8) shl 8) or interpolate(0)
}
