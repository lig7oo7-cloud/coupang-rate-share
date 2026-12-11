package com.coupangrate.share.core

import com.coupangrate.share.core.OfferTracker.Result.ACCEPT
import com.coupangrate.share.core.OfferTracker.Result.REJECT
import com.coupangrate.share.core.OfferTracker.Result.TIMEOUT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 가상의 배달 화면 순서로 자동 세기와 화면 읽기를 확인한다. */
class FieldReplayTest {
    private val results = mutableListOf<OfferTracker.Result>()
    private val tracker = CoupangDefaults.tracker { results.add(it) }

    private fun at(h: Int, m: Int, s: Int, ms: Int = 0) = ((h * 60 + m) * 60 + s) * 1000L + ms

    private val online = listOf("지도", "NAVER", "온라인 상태입니다", "10,000￦", "골드 유지 도전 중", "50P 남음",
        "캠페인", "탭 3개 중 1번째", "리워드 프로그램", "탭 3개 중 2번째", "대기 주문", "탭 3개 중 3번째",
        "현재 그룹", "2/4 - 2/11")
    private val searching = online.map { if (it == "온라인 상태입니다") "가까운 주문을 찾는 중" else it }

    private fun offer(store: String, fee: String, p: String, km: String) = listOf("지도", "NAVER", "즉시배정", "멀티",
        "상세", store, fee, p, "골드 +30%", "거리할증", "지원금", "포함", "배달거리 $km (실제경로)",
        "조건에 맞거나 진행중인 미션이 없습니다", "주문 수락")

    private fun pickup(code: String, store: String, addr: String) = listOf("지도", "NAVER", "배달목록", "신규 주문",
        "픽업", code, store, addr, "복사", "주문 번호", code)

    /** 10:23 콜: 45초 동안 그대로 두었다가 대기 화면으로 돌아감 → 거절(시간 초과)로 센다. */
    @Test fun offerLeftAloneIsRejected() {
        tracker.onScreen(searching, at(10, 23, 8, 0))
        tracker.onScreen(online, at(10, 23, 10, 910))
        tracker.onScreen(offer("가짜마라탕 가짜점", "6,200원", "9P", "1.7km"), at(10, 23, 13, 310))
        tracker.onScreen(online, at(10, 23, 58, 710))
        tracker.onScreen(online.filter { it != "골드 유지 도전 중" && it != "50P 남음" }, at(10, 23, 59, 10))
        tracker.onScreen(searching, at(10, 24, 1, 610))
        assertEquals(1, results.size)
        assertTrue(results[0] == REJECT || results[0] == TIMEOUT)
    }

    /** 10:24 콜: [주문 수락]을 눌렀지만 누름 글자는 비었다. 곧 픽업 화면에 새 주문번호 → 수락. */
    @Test fun acceptWithEmptyClickThenPickupScreen() {
        tracker.onScreen(searching, at(10, 24, 46, 410))
        tracker.onScreen(online, at(10, 24, 49, 210))
        tracker.onScreen(offer("가짜누들스", "12,500원", "20P", "5.5km"), at(10, 24, 51, 110))
        tracker.onClick("", at(10, 24, 54, 810))
        tracker.onScreen(listOf("지도", "NAVER", "배달목록"), at(10, 24, 55, 310))
        tracker.onScreen(pickup("3TST4C", "가짜누들스", "서울특별시 서초구 가짜천로3안길 9 2층"), at(10, 24, 55, 710))
        assertEquals(listOf(ACCEPT), results)
        assertTrue(tracker.lastReason.contains("3TST4C"))
    }

    /** 10:49 콜: 누른 뒤 단추만 빠진 콜 화면이 잠깐 남았다가 픽업 화면 → 수락. */
    @Test fun acceptWhenOfferLingersWithoutButton() {
        tracker.onScreen(online, at(10, 49, 7, 710))
        tracker.onScreen(listOf("지도", "NAVER", "가까운 주문을 찾는 중", "20,000￦"), at(10, 49, 10, 710))
        val o = offer("가짜 커틀릿", "6,300원", "8P", "1.3km")
        tracker.onScreen(o, at(10, 49, 10, 910))
        tracker.onClick("", at(10, 49, 21, 110))
        tracker.onScreen(o.dropLast(1), at(10, 49, 21, 510))
        tracker.onScreen(pickup("2TST3B", "가짜 커틀릿", "서울 관악구 가짜로7길 12 지하 1층 2호"), at(10, 49, 22, 110))
        assertEquals(listOf(ACCEPT), results)
    }

    /** 배달 중(주문번호 보이는 화면)에 온 콜을 그냥 넘기면, 원래 배달 화면으로 돌아와도 수락이 아니다. */
    @Test fun ignoredOfferDuringDeliveryIsNotAccept() {
        val delivering = listOf("지도", "NAVER", "고객님께 배달중", "배달목록", "신규 주문", "4TST5D",
            "서울 관악구 가짜순환로 555 가짜오피스텔 707호", "복사", "배달 방법")
        tracker.onScreen(delivering, at(10, 40, 0, 0))
        tracker.onScreen(listOf("지도", "NAVER", "배달목록"), at(10, 40, 3, 0))
        tracker.onScreen(offer("가짜김밥", "5,000원", "7P", "1.1km"), at(10, 40, 5, 0))
        tracker.onScreen(delivering, at(10, 40, 50, 0))
        assertEquals(listOf(REJECT), results)
    }

    @Test fun offerScreenFeeAndDistance() {
        val o = OfferParser.parse(offer("가짜누들스", "12,500원", "20P", "5.5km"))
        assertEquals(12500, o.fee)
        assertEquals(5.5, o.distanceKm!!, 0.001)
    }

    @Test fun pickupAndDropAddressesAndOrderNumber() {
        val a = AddressParser(CoupangDefaults.split(CoupangDefaults.ADDR_PICKUP), CoupangDefaults.split(CoupangDefaults.ADDR_DROP))
        // 가능한 두 가지 순서
        val p1 = a.parse(listOf("지도", "NAVER", "배달목록", "신규 주문", "픽업", "1TST2A", "가짜김밥 가짜역점",
            "서울특별시 관악구 가짜순환로99길 7 제 201호", "복사", "주문 번호", "1TST2A", "매장찾기 팁"))
        assertEquals("가짜김밥 가짜역점", p1.storeName)
        assertEquals("서울특별시 관악구 가짜순환로99길 7 제 201호", p1.pickupAddress)
        val p2 = a.parse(listOf("지도", "NAVER", "픽업", "2TST3B", "배달목록", "가짜 커틀릿", "신규 주문",
            "서울 관악구 가짜로7길 12 지하 1층 2호", "복사", "2TST3B", "가짜 메뉴", "x 1개", "13,500원"))
        assertEquals("가짜 커틀릿", p2.storeName)
        assertEquals("서울 관악구 가짜로7길 12 지하 1층 2호", p2.pickupAddress)
        val d = a.parse(listOf("지도", "NAVER", "고객님께 배달중", "배달목록", "신규 주문", "2TST3B",
            "서울 관악구 가짜순환로 555 가짜오피스텔 707호", "복사", "배달 방법"))
        assertEquals("서울 관악구 가짜순환로 555 가짜오피스텔 707호", d.dropAddress)
        assertNull(d.pickupAddress)

        val o = OrderNoParser(CoupangDefaults.split(CoupangDefaults.ORDER))
        assertEquals("1TST2A", o.parse(listOf("픽업", "주문 번호", "1TST2A")))
        assertEquals("2TST3B", o.parse(listOf("고객님께 배달중", "배달목록", "신규 주문", "2TST3B", "주소")))
        assertEquals("123456", o.parse(listOf("주문번호 123456")))
        assertNull(o.parse(listOf("LONGWORD", "NAVER", "10,000￦", "1600", "2/4 - 2/11", "010-1234-5678")))
    }

    @Test fun pointsFromRewardTabAndHome() {
        val p = PointParser()
        val tab = p.parse(listOf("골드", "20~35% 리워드", "도전 중", "4000P 필요", "3000P 누적", "50P 남음",
            "이번 주", "1000P 최소", "1500", "1000"))!!
        assertEquals(3000, tab.accumulated)
        assertEquals(4000, tab.needed)
        assertEquals(50, tab.remaining)
        val home = p.parse(listOf("배달을 시작해보세요 ➔", "30,000￦", "골드 유지 도전 중", "40P 남음"))!!
        assertNull(home.accumulated)
        assertEquals(40, home.remaining)
        // 콜 화면의 "9P"는 포인트 기록이 아니다
        assertNull(p.parse(listOf("즉시배정", "6,200원", "9P", "주문 수락")))
    }

    @Test fun onlineOfflineAndDeliveredScreens() {
        assertTrue(ScreenMarks.hasAny(online, CoupangDefaults.split(CoupangDefaults.ON_SCREEN)))
        assertTrue(ScreenMarks.hasAny(listOf("지도", "배달을 시작해보세요 ➔"), CoupangDefaults.split(CoupangDefaults.OFF_SCREEN)))
        val done = CoupangDefaults.split(CoupangDefaults.DONE)
        assertEquals("가짜 커틀릿", ScreenMarks.deliveredStore(listOf("가짜 커틀릿 배달 완료", "6,300원", "기본 수수료"), done))
        assertNull(ScreenMarks.deliveredStore(listOf("배달 완료 사진", "배달 완료 후 인증 사진을 꼭 찍어주세요"), done))
    }
}
