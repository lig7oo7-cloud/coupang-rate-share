package com.coupangrate.share.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripMathTest {
    @Test fun skipsInaccurateFastAndStalePointsWithoutMovingAnchor() {
        val points = listOf(
            GpsPoint(0.0, 0.0, 50.0, 0),
            GpsPoint(0.0, 0.001, 51.0, 10_000),
            GpsPoint(0.0, 1.0, 5.0, 15_000),
            GpsPoint(0.0, 0.002, 5.0, 20_000),
            GpsPoint(0.001, 0.002, 5.0, 20_000),
            GpsPoint(0.0, 0.003, 5.0, 30_000),
        )
        assertEquals(0.333585, TripMath.distanceKm(points), 0.000001)
        assertEquals(0.0, TripMath.distanceKm(emptyList()), 0.0)
    }

    @Test fun comparesFeeAndDistanceAgainstOfferedDistance() {
        val comparison = TripMath.compare(4200, 2.0, 3.0)
        assertEquals(2100.0, comparison.offeredWonPerKm!!, 0.0)
        assertEquals(1400.0, comparison.actualWonPerKm!!, 0.0)
        assertEquals(1.0, comparison.differenceKm!!, 0.0)
        assertEquals(50.0, comparison.differencePercent!!, 0.0)
    }

    @Test fun leavesRatesUndefinedForZeroOrMissingDistances() {
        val comparison = TripMath.compare(null, 0.0, 2.0)
        assertNull(comparison.offeredWonPerKm)
        assertNull(comparison.actualWonPerKm)
        assertNull(comparison.differencePercent)
        assertEquals(2.0, comparison.differenceKm!!, 0.0)
        assertNull(TripMath.compare(4200, null, 2.0).differenceKm)
    }
}
