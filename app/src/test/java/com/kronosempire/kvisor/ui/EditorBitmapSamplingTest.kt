package com.kronosempire.kvisor.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class EditorBitmapSamplingTest {
    @Test
    fun usesNoSamplingWhenImageFitsWorkingBound() {
        assertEquals(1, calculateEditorSampleSize(4096))
        assertEquals(1, calculateEditorSampleSize(1))
    }

    @Test
    fun roundsUpToNextPowerOfTwoAtBoundaries() {
        assertEquals(2, calculateEditorSampleSize(4097))
        assertEquals(2, calculateEditorSampleSize(8192))
        assertEquals(4, calculateEditorSampleSize(8193))
        assertEquals(4, calculateEditorSampleSize(16384))
        assertEquals(8, calculateEditorSampleSize(32768))
        assertEquals(16, calculateEditorSampleSize(32769))
    }

    @Test
    fun supportsCustomWorkingDimension() {
        assertEquals(8, calculateEditorSampleSize(1001, 250))
        assertEquals(1, calculateEditorSampleSize(200, 250))
    }

    @Test
    fun invalidDimensionsFallBackToNoSampling() {
        assertEquals(1, calculateEditorSampleSize(0))
        assertEquals(1, calculateEditorSampleSize(-10))
        assertEquals(1, calculateEditorSampleSize(100, 0))
    }
}
