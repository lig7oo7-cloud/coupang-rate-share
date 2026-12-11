package com.coupangrate.share.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DistrictTest {
    @Test fun picksGuThenGunThenSi() {
        assertEquals("관악구", District.of("서울특별시 관악구 가짜순환로99길 7 제 201호"))
        assertEquals("서초구", District.of("서울 서초구 가짜천로3안길 9 2층"))
        assertEquals("동작구", District.of("동작구 가짜로 1"))
        assertEquals("분당구", District.of("경기 성남시 분당구 가짜로 2"))
        assertEquals("부천시", District.of("경기 부천시 가짜로 3"))
        assertEquals("양평군", District.of("경기도 양평군 가짜면 4"))
        assertNull(District.of("서울특별시 가짜로 5"))
        assertNull(District.of(null))
    }

    @Test fun summaryByHour() {
        val s = District.summarize(listOf(
            District.Visit(12, "관악구", 4000), District.Visit(12, "관악구", 3000),
            District.Visit(12, "동작구", 5000), District.Visit(18, "서초구", 6000),
            District.Visit(19, null, 2000),
        ))
        assertEquals(listOf("관악구", "동작구", "서초구", District.UNKNOWN), s.districts)
        assertEquals(mapOf("관악구" to 2, "동작구" to 1), s.byHour[12])
        assertEquals(3, s.maxPerHour)
        assertEquals(7000, s.fee["관악구"])
        assertEquals(listOf(12, 18, 19), s.hours)
    }

    @Test fun smallDistrictsGoToOther() {
        val v = listOf("가구", "나구", "다구").map { District.Visit(10, it, null) } +
            List(3) { District.Visit(11, "관악구", null) }
        val s = District.summarize(v, maxColors = 1)
        assertEquals(listOf("관악구", District.OTHER), s.districts)
        assertEquals(3, s.count[District.OTHER])
    }
}
