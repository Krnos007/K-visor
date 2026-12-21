package com.kronosempire.kvisor.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrBackgroundInterpolationTest {
    @Test
    fun preservesSampledTopAndBottomEdges() {
        val topLeft = 0xff000000.toInt()
        val topRight = 0xffffffff.toInt()
        val bottomLeft = 0xff204060.toInt()
        val bottomRight = 0xff80a0c0.toInt()
        val topMid = interpolateOcrBackgroundColor(
            topLeft, bottomLeft, topLeft, topRight,
            topLeft, topRight, bottomLeft, bottomRight, 0.5f, 0f
        )
        val bottomMid = interpolateOcrBackgroundColor(
            topRight, bottomRight, bottomLeft, bottomRight,
            topLeft, topRight, bottomLeft, bottomRight, 0.5f, 1f
        )
        assertEquals(0xff7f7f7f.toInt(), topMid)
        assertEquals(0xff507090.toInt(), bottomMid)
    }

    @Test
    fun preservesLeftAndRightEdges() {
        val tl = 0xff000000.toInt()
        val tr = 0xff204060.toInt()
        val bl = 0xff80a0c0.toInt()
        val br = 0xffffffff.toInt()
        val leftMid = interpolateOcrBackgroundColor(
            tl, bl, tl, tr, tl, tr, bl, br, 0f, 0.5f
        )
        val rightMid = interpolateOcrBackgroundColor(
            tr, br, tl, tr, tl, tr, bl, br, 1f, 0.5f
        )
        assertEquals(0xff405060.toInt(), leftMid)
        assertEquals(0xff8f9faf.toInt(), rightMid)
    }

    @Test
    fun keepsUniformBackgroundUniform() {
        val color = 0xff336699.toInt()
        assertEquals(color, interpolateOcrBackgroundColor(
            color, color, color, color, color, color, color, color, 0.37f, 0.62f
        ))
    }
}
