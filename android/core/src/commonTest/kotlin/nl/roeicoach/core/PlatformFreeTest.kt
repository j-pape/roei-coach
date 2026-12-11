package nl.roeicoach.core

import kotlin.test.Test
import kotlin.test.assertEquals

/** The multiplatform replacements for `Math.round` and `String.format("%.nf")` must give the same result on every platform as the JVM. */
class PlatformFreeTest {
    @Test fun roundHalfUpIsHalfUp() {
        assertEquals(3L, roundHalfUp(2.5))
        assertEquals(-2L, roundHalfUp(-2.5))
        assertEquals(-3L, roundHalfUp(-2.6))
        assertEquals(0L, roundHalfUp(0.49999999999999994))
        assertEquals(1L, roundHalfUp(0.5))
        assertEquals(0L, roundHalfUp(Double.NaN))
        assertEquals(Long.MAX_VALUE, roundHalfUp(Double.POSITIVE_INFINITY))
        assertEquals(Long.MIN_VALUE, roundHalfUp(Double.NEGATIVE_INFINITY))
    }

    @Test fun formatFixedRoundsHalfUpOnTheShortestRepresentation() {
        assertEquals("3", formatFixed(2.5, 0))
        assertEquals("0", formatFixed(0.4, 0))
        assertEquals("1", formatFixed(0.5, 0))
        assertEquals("0.2", formatFixed(0.15, 1))
        assertEquals("0.1", formatFixed(0.05, 1))
        assertEquals("10.0", formatFixed(9.96, 1))
        assertEquals("100", formatFixed(99.5, 0))
        assertEquals("12.3", formatFixed(12.34, 1))
        assertEquals("-12.4", formatFixed(-12.35, 1))
        assertEquals("-0", formatFixed(-0.4, 0))
        assertEquals("0.0", formatFixed(0.0, 1))
        assertEquals("0.0", formatFixed(1e-9, 1))
        assertEquals("12345678901", formatFixed(1.2345678901E10, 0))
        assertEquals("NaN", formatFixed(Double.NaN, 1))
        assertEquals("Infinity", formatFixed(Double.POSITIVE_INFINITY, 1))
    }
}
