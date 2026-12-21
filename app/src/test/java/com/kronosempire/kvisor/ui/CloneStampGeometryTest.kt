package com.kronosempire.kvisor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class CloneStampGeometryTest {
    @Test
    fun preservesSourceOffsetAlongTargetPath() {
        val samples = buildCloneStampSamples(
            sourceX = 0.2f, sourceY = 0.3f,
            targetPoints = listOf(0.6f to 0.5f, 0.7f to 0.5f),
            imageWidth = 100, imageHeight = 100, brushRadiusPx = 10f
        )
        assertEquals(20, samples.first().sourceX)
        assertEquals(60, samples.first().targetX)
        val last = samples.last()
        assertEquals(30, last.sourceX)
        assertEquals(70, last.targetX)
    }

    @Test
    fun interpolatesLongSegmentsToAvoidGaps() {
        val samples = buildCloneStampSamples(
            sourceX = 0.1f, sourceY = 0.1f,
            targetPoints = listOf(0.1f to 0.1f, 0.9f to 0.1f),
            imageWidth = 200, imageHeight = 100, brushRadiusPx = 8f
        )
        assertTrue(samples.size > 20)
        assertEquals(20, samples.first().targetX)
        assertEquals(180, samples.last().targetX)
        // Rounded pixel centers must remain close enough for the feathered
        // brush's opaque cores to overlap along a straight stroke.
        val maxGap = samples.zipWithNext().maxOf { (a, b) ->
            hypot((b.targetX - a.targetX).toFloat(), (b.targetY - a.targetY).toFloat())
        }
        assertTrue("clone stamp spacing left a visible gap: $maxGap", maxGap <= 6f)
    }

    @Test
    fun clampsSourceAndTargetSamplesToImageEdges() {
        val samples = buildCloneStampSamples(
            sourceX = -0.4f, sourceY = 1.4f,
            targetPoints = listOf(-0.2f to 1.3f, 1.2f to -0.3f),
            imageWidth = 31, imageHeight = 17, brushRadiusPx = 4f
        )
        assertTrue(samples.isNotEmpty())
        samples.forEach { sample ->
            assertTrue(sample.sourceX in 0 until 31)
            assertTrue(sample.sourceY in 0 until 17)
            assertTrue(sample.targetX in 0 until 31)
            assertTrue(sample.targetY in 0 until 17)
        }
    }

    @Test
    fun returnsEmptyForInvalidInputs() {
        assertTrue(buildCloneStampSamples(0.1f, 0.1f, emptyList(), 100, 100, 5f).isEmpty())
        assertTrue(buildCloneStampSamples(0.1f, 0.1f, listOf(0.2f to 0.2f), 0, 100, 5f).isEmpty())
    }
}
