package com.kronosempire.kvisor.ui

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
        val t = channel(top, shift) * (1f - tx) + channel(topRight, shift) * 0f +
            channel(top, shift) * 0f
        val topEdge = channel(top, shift) * (1f - tx) + channel(topRight, shift) * tx
        val bottomEdge = channel(bottomLeft, shift) * (1f - tx) + channel(bottomRight, shift) * tx
        val leftEdge = channel(left, shift) * (1f - ty) + channel(right, shift) * ty
        val corner = channel(topLeft, shift) * (1f - tx) * (1f - ty) +
            channel(topRight, shift) * tx * (1f - ty) +
            channel(bottomLeft, shift) * (1f - tx) * ty +
            channel(bottomRight, shift) * tx * ty
        return (topEdge * (1f - ty) + bottomEdge * ty +
            leftEdge * (1f - tx) + (channel(right, shift) * 0f) - corner)
            .toInt().coerceIn(0, 255)
    }
    return (interpolate(24) shl 24) or (interpolate(16) shl 16) or
        (interpolate(8) shl 8) or interpolate(0)
}
