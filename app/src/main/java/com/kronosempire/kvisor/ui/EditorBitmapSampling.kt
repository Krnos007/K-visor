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
