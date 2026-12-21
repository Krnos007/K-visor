package com.kronosempire.kvisor.ui

/**
 * Returns the smallest power-of-two decode sample that keeps the largest
 * decoded dimension at or below [maxWorkingDimension].
 */
internal fun calculateEditorSampleSize(
    maxDimension: Int,
    maxWorkingDimension: Int = 4096
): Int {
    if (maxDimension <= 0 || maxWorkingDimension <= 0) return 1
    var sample = 1
    while ((maxDimension.toLong() + sample.toLong() - 1L) / sample > maxWorkingDimension.toLong() && sample < (1 shl 30)) {
        sample *= 2
    }
    return sample
}


/**
 * Preview bitmaps are only shown in a compact editor viewport. Keep their
 * longest edge bounded to reduce transient ARGB allocations during editing.
 * The original bitmap remains untouched and full resolution for saving.
 */
internal fun calculateEditorPreviewSize(
    width: Int,
    height: Int,
    maxDimension: Int = 1600
): Pair<Int, Int> {
    if (width <= 0 || height <= 0 || maxDimension <= 0) return 1 to 1
    val largest = maxOf(width, height)
    if (largest <= maxDimension) return width to height
    val scale = maxDimension.toDouble() / largest.toDouble()
    return (width * scale).toInt().coerceAtLeast(1) to
        (height * scale).toInt().coerceAtLeast(1)
}
