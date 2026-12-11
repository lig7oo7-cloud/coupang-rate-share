package com.coupangrate.share.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddressParserTest {
    private val p = AddressParser()

    @Test fun recognizesAddressesAndRejectsLookalikes() {
        assertTrue(p.isAddress("서울 강남구 가짜대로 123"))
        assertTrue(p.isAddress("가짜동 123-45"))
        assertTrue(p.isAddress("중구 예시동 12"))
        assertTrue(p.isAddress("견본로 235번지"))
        assertFalse(p.isAddress("거리 2.3km"))
        assertFalse(p.isAddress("추가 2개"))
        assertFalse(p.isAddress("배달비 4,200원"))
        assertFalse(p.isAddress("남은 시간 12초"))
    }

    @Test fun labelsPickupAndDropByKeywords() {
        val r = p.parse(listOf(
            "가게", "가짜치킨 예시점", "서울 강남구 가짜대로 123",
            "고객", "서울 강남구 가짜안길 45-6 101동 1203호",
        ))
        assertEquals("가짜치킨 예시점", r.storeName)
        assertEquals("서울 강남구 가짜대로 123", r.pickupAddress)
        assertEquals("서울 강남구 가짜안길 45-6 101동 1203호", r.dropAddress)
    }

    @Test fun dropFirstWhenLabeled() {
        val r = p.parse(listOf("배달지", "가짜안길 45-6", "픽업", "가짜버거", "가짜대로 9"))
        assertEquals("가짜안길 45-6", r.dropAddress)
        assertEquals("가짜대로 9", r.pickupAddress)
        assertEquals("가짜버거", r.storeName)
    }

    @Test fun unlabeledUsesOrder() {
        val r = p.parse(listOf("가짜구이 예시점", "가상로 100", "예시로 200"))
        assertEquals("가상로 100", r.pickupAddress)
        assertEquals("예시로 200", r.dropAddress)
        assertEquals("가짜구이 예시점", r.storeName)
    }

    @Test fun nothingWhenNoAddress() {
        val r = p.parse(listOf("6,300원", "1.3km", "수락"))
        assertNull(r.pickupAddress); assertNull(r.dropAddress); assertNull(r.storeName)
    }
}
