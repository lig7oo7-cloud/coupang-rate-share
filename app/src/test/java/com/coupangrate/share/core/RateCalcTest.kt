package com.coupangrate.share.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RateCalcTest {
    @Test fun exactRateUsesPreviousIntegerAsDropTarget() {
        val result = compute(150, 75.0, 0, 0)
        assertEquals(200, result.offered)
        assertEquals(150, result.accepted)
        assertEquals(75.0, result.rate, 0.0)
        assertEquals(0.12, result.ifAccept, 0.0)
        assertEquals(-0.37, result.ifReject, 0.0)
        assertEquals(76, result.nextTarget)
        assertEquals(9, result.acceptsToNextPercent)
        assertEquals(74, result.dropTarget)
        assertEquals(3, result.rejectsToDropPercent)
    }

    @Test fun fractionalRateUsesPreviousIntegerAsDropTarget() {
        val result = compute(150, 75.0, 1, 0)
        assertEquals(74, result.dropTarget)
        assertEquals(4, result.rejectsToDropPercent)
    }

    @Test fun handlesEmptyHistoryAndUnreachableTargets() {
        val empty = compute(0, 0.0, 0, 0)
        assertEquals(0, empty.accepted)
        assertEquals(0, empty.offered)
        assertEquals(0.0, empty.rate, 0.0)
        assertEquals(100.0, empty.ifAccept, 0.0)
        assertNull(empty.dropTarget)
        assertNull(compute(99, 99.0, 0, 0).acceptsToNextPercent)
        val low = compute(1, 1.0, 0, 0)
        assertEquals(0, low.dropTarget)
        assertNull(low.rejectsToDropPercent)
    }
}
