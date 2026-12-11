package com.coupangrate.share.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfferParserTest {
    @Test fun selectsLargestFeeAndExplicitTotal() {
        val offer = OfferParser.parse(listOf(
            "3,500원", "3500 원", "₩3,800", "배달비 4,200원",
            "픽업 850m 배달 2.3 km 총 3.1km",
        ))
        assertEquals(4200, offer.fee)
        assertEquals("4,200원", offer.rawFeeText)
        assertEquals(0.85, offer.pickupKm!!, 0.00001)
        assertEquals(2.3, offer.dropKm!!, 0.00001)
        assertEquals(3.1, offer.distanceKm!!, 0.00001)
        assertEquals("3.1km", offer.rawDistText)
    }

    @Test fun parsesSplitLabelsAndSumsBothSegments() {
        val offer = OfferParser.parse(listOf("가게", "850m", "고객", "2.3km"))
        assertEquals(3.15, offer.distanceKm!!, 0.00001)
        assertEquals("850m + 2.3km", offer.rawDistText)
    }

    @Test fun handlesSingleAndMissingDistance() {
        assertEquals(0.85, OfferParser.parse(listOf("850m")).distanceKm!!, 0.00001)
        assertNull(OfferParser.parse(listOf("12분")).distanceKm)
        assertNull(OfferParser.parse(listOf("12분")).fee)
    }

    @Test fun acceptsConfiguredPatternsAndLabels() {
        val parser = OfferParser(
            feeRegex = Regex("""금액=(\d+)"""),
            distanceRegex = Regex("""(\d+)\s+(KM)"""),
            totalKeywords = listOf("전체"),
        )
        val offer = parser.parse(listOf("금액=5000", "전체 4 KM", "2 KM"))
        assertEquals(5000, offer.fee)
        assertEquals(4.0, offer.distanceKm!!, 0.0)
    }
}
