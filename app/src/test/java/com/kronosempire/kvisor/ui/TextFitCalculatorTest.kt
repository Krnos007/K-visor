package com.kronosempire.kvisor.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TextFitCalculatorTest {
    @Test
    fun keepsTextAtOriginalSizeWhenItFits() {
        assertEquals(1f, calculateTextFitScale(20f, 300f, 60f, 180f, 24f, 1), 0.0001f)
    }

    @Test
    fun shrinksTextToFitWidth() {
        assertEquals(0.5f, calculateTextFitScale(20f, 100f, 100f, 200f, 24f, 1), 0.0001f)
    }

    @Test
    fun shrinksMultilineTextToFitHeight() {
        val expected = 40f / (24f + 2f * 22.4f)
        assertEquals(expected, calculateTextFitScale(20f, 300f, 40f, 100f, 24f, 3), 0.0001f)
    }

    @Test
    fun neverEnlargesTextAndHandlesInvalidMeasurements() {
        assertEquals(1f, calculateTextFitScale(20f, 500f, 200f, 100f, 24f, 1), 0.0001f)
        assertEquals(1f, calculateTextFitScale(0f, 100f, 100f, 50f, 20f, 1), 0.0001f)
    }
}
