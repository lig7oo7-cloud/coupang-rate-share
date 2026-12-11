package com.coupangrate.share.core

import com.coupangrate.share.core.OfferTracker.Result.ACCEPT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 묶음 콜 파싱에 가상의 주문을 사용한다. */
class BundleTest {
    private val bundleOffer = listOf("지도", "NAVER", "즉시배정", "멀티", "상세", "15,000원", "20P", "골드 +30%",
        "거리할증", "포함", "주문 3건", "배달거리 4.0km", "가짜카레 가짜점", "7,000원", "12P", "가짜라멘",
        "4,500원", "6P", "가짜치킨 가짜대점", "3,500원", "2P", "주문 수락")

    @Test fun parsesBundleOrders() {
        val b = BundleParser.parse(bundleOffer)!!
        assertEquals(3, b.size)
        assertEquals(BundleOrder("가짜카레 가짜점", 7000, 12), b[0])
        assertEquals(BundleOrder("가짜라멘", 4500, 6), b[1])
        assertEquals(BundleOrder("가짜치킨 가짜대점", 3500, 2), b[2])
        // 합계 금액·거리는 기존 읽기 그대로
        val o = OfferParser.parse(bundleOffer)
        assertEquals(15000, o.fee)
        assertEquals(4.0, o.distanceKm!!, 0.001)
    }

    @Test fun singleOfferIsNotBundle() {
        assertNull(BundleParser.parse(listOf("즉시배정", "멀티", "상세", "가짜김밥", "5,000원", "7P",
            "배달거리 1.1km (실제경로)", "주문 수락")))
        assertNull(BundleParser.parse(listOf("주문 1건", "배달거리 1.0km", "가짜", "1,000원", "1P", "주문 수락")))
    }

    @Test fun bundleOfferIsAnOfferAndAcceptIsCounted() {
        val results = mutableListOf<OfferTracker.Result>()
        val t = CoupangDefaults.tracker { results.add(it) }
        val online = listOf("지도", "NAVER", "온라인 상태입니다", "10,000￦", "골드 유지 도전 중", "10P 남음", "캠페인")
        t.onScreen(online, 0)
        t.onScreen(listOf("지도", "NAVER"), 1_000)
        assertTrue(t.isOfferScreen(bundleOffer))
        t.onScreen(bundleOffer, 1_200)
        t.onClick("", 6_000)
        t.onScreen(bundleOffer.dropLast(6), 6_700) // 단추가 빠진 채 잠깐 남음
        t.onScreen(listOf("지도", "NAVER"), 6_750)
        t.onScreen(listOf("지도", "NAVER", "배달목록", "신규 주문", "픽업", "5TST6E", "가짜카레 가짜점",
            "서울 관악구 가짜로14길 3 2층", "복사", "주문 번호", "5TST6E"), 7_200)
        assertEquals(listOf(ACCEPT), results)
    }

    /** 실기기 오류: 사진 화면의 "밀어서 배달 완료" 단추를 완료 화면으로 보고 배달을 일찍 끝냈다. */
    @Test fun slideButtonIsNotDeliveredScreen() {
        val done = CoupangDefaults.split(CoupangDefaults.DONE)
        assertNull(ScreenMarks.deliveredStore(listOf("배달 완료 사진", "주변 환경", "배달 음식", "다시 찍기",
            "사진 추가", "밀어서 배달 완료"), done))
        assertEquals("가짜치킨 가짜대점", ScreenMarks.deliveredStore(listOf("가짜치킨 가짜대점 배달 완료",
            "3,500원", "기본 수수료", "다음 배달 시작하기", "닫기"), done))
    }

    /** 배달목록 전체 화면에는 주문번호가 여러 개 → 한 배달에 넣으면 안 된다. */
    @Test fun overviewScreenHasSeveralCodes() {
        val overview = listOf("배달목록", "픽업", "가짜카레 가짜점", "조리완료", "가짜로14길 3 2층", "5TST6E",
            "픽업", "가짜라멘", "6TST7F", "4분 후 조리완료 예상", "배달", "가짜동 1-2 101호", "7TST8G")
        assertEquals(setOf("5TST6E", "6TST7F", "7TST8G"), OrderNoParser.allCodes(overview))
        assertEquals(1, OrderNoParser.allCodes(listOf("고객님께 배달중", "5TST6E", "서울 관악구 가짜로 1")).size)
    }
}
