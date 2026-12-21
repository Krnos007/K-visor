package com.kronosempire.kvisor.ui

import kotlin.math.min

/** Returns a scale that keeps a centered text block inside its target rectangle. */
internal fun calculateTextFitScale(
    initialTextSize: Float,
    maxWidth: Float,
    maxHeight: Float,
    measuredWidth: Float,
    fontHeight: Float,
    lineCount: Int
): Float {
    if (initialTextSize <= 0f || maxWidth <= 0f || maxHeight <= 0f ||
        measuredWidth <= 0f || fontHeight <= 0f || lineCount <= 0
    ) return 1f

    val lineSpacing = initialTextSize * 1.12f
    val naturalHeight = fontHeight + (lineCount - 1).coerceAtLeast(0) * lineSpacing
    val widthScale = maxWidth / measuredWidth
    val heightScale = maxHeight / naturalHeight
    return min(1f, min(widthScale, heightScale)).coerceAtLeast(0.05f)
}
