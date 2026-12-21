package com.kronosempire.kvisor.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrBackgroundInterpolationTest {
    @Test
    fun preservesTopAndBottomEdgeSamples() {
        val tl = 0xff000000.toInt()
        val tr = 0xffffffff.toInt()
        val bl = 0xff204060.toInt()
        val br = 0xff80a0c0.toInt()
        val topMid = 0xff808080.toInt()
        val bottomMid = 0xff507090.toInt()
        assertEquals(topMid, interpolateOcrBackgroundColor(
            topMid, bottomMid, tl, tr, tl, tr, bl, br, 0.5f, 0f
        ))
        assertEquals(bottomMid, interpolateOcrBackgroundColor(
            topMid, bottomMid, bl, br, tl, tr, bl, br, 0.5f, 1f
        ))
    }

    @Test
    fun preservesLeftAndRightEdgeSamples() {
        val tl = 0xff000000.toInt()
        val tr = 0xff204060.toInt()
        val bl = 0xff80a0c0.toInt()
        val br = 0xffffffff.toInt()
        val leftMid = 0xff405060.toInt()
        val rightMid = 0xff90a0b0.toInt()
        assertEquals(leftMid, interpolateOcrBackgroundColor(
            tl, bl, leftMid, rightMid, tl, tr, bl, br, 0f, 0.5f
        ))
        assertEquals(rightMid, interpolateOcrBackgroundColor(
            tr, br, leftMid, rightMid, tl, tr, bl, br, 1f, 0.5f
        ))
    }

    @Test
    fun keepsUniformBackgroundUniform() {
        val color = 0xff336699.toInt()
        assertEquals(color, interpolateOcrBackgroundColor(
            color, color, color, color, color, color, color, color, 0.37f, 0.62f
        ))
    }
}
