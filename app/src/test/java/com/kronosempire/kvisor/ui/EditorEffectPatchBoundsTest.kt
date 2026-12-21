package com.kronosempire.kvisor.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class EditorEffectPatchBoundsTest {
    @Test
    fun blurAddsPaddingAroundStrokeToAvoidCropEdgeSeams() {
        assertEquals(
            EditorEffectPatchBounds(88, 188, 312, 412),
            calculateEditorEffectPatchBounds(100, 200, 300, 400, 1000, 1000, 6, true)
        )
    }

    @Test
    fun blurPaddingIsClampedAtImageEdges() {
        assertEquals(
            EditorEffectPatchBounds(0, 0, 112, 112),
            calculateEditorEffectPatchBounds(0, 0, 100, 100, 1000, 1000, 6, true)
        )
    }

    @Test
    fun pixelationAlignsPatchToStableImageSpaceGrid() {
        assertEquals(
            EditorEffectPatchBounds(88, 198, 330, 440),
            calculateEditorEffectPatchBounds(101, 203, 321, 431, 1000, 1000, 22, false)
        )
    }

    @Test
    fun patchAlwaysContainsClampedStrokeAndHasPositiveArea() {
        val patch = calculateEditorEffectPatchBounds(
            -50, 990, 1200, 1200, 1000, 1000, 22, false
        )
        assertEquals(0, patch.left)
        assertEquals(990, patch.top)
        assertEquals(1000, patch.right)
        assertEquals(1000, patch.bottom)
    }

    @Test
    fun invalidImageDimensionsReturnSafeFallback() {
        assertEquals(
            EditorEffectPatchBounds(0, 0, 1, 1),
            calculateEditorEffectPatchBounds(0, 0, 1, 1, 0, 100, 6, true)
        )
    }
}
