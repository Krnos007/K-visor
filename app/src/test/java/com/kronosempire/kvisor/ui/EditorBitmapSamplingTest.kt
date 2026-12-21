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

    @Test
    fun previewSizeDoesNotUpscaleImagesThatAlreadyFit() {
        assertEquals(1200 to 800, calculateEditorPreviewSize(1200, 800))
        assertEquals(800 to 1200, calculateEditorPreviewSize(800, 1200))
    }

    @Test
    fun previewSizeBoundsLargestEdgeAndPreservesAspectRatio() {
        assertEquals(1600 to 900, calculateEditorPreviewSize(4000, 2250))
        assertEquals(900 to 1600, calculateEditorPreviewSize(2250, 4000))
        assertEquals(1600 to 1600, calculateEditorPreviewSize(6000, 6000))
    }

    @Test
    fun previewSizeHandlesInvalidDimensionsSafely() {
        assertEquals(1 to 1, calculateEditorPreviewSize(0, 100))
        assertEquals(1 to 1, calculateEditorPreviewSize(100, -1))
        assertEquals(1 to 1, calculateEditorPreviewSize(100, 100, 0))
    }
}
