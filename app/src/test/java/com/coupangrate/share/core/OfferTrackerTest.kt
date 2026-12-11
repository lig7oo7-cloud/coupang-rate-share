package com.coupangrate.share.core

import com.coupangrate.share.core.OfferTracker.Result.ACCEPT
import com.coupangrate.share.core.OfferTracker.Result.REJECT
import com.coupangrate.share.core.OfferTracker.Result.TIMEOUT
import com.coupangrate.share.core.OfferTracker.Result.UNKNOWN
import org.junit.Assert.assertEquals
import org.junit.Test

class OfferTrackerTest {
    private val results = mutableListOf<OfferTracker.Result>()
    private val tracker = OfferTracker(timeoutMs = 15_000) { results.add(it) }
    private val offer = listOf("새로운 주문", "3,500원", "2.1km", "수락하기", "거절")
    private val delivering = listOf("픽업하러 가는 중", "3,500원", "2.1km")

    @Test fun acceptThenRejectAreCountedOnce() {
        tracker.onScreen(offer, 0)
        tracker.onClick("수락하기", 2_000)
        tracker.onScreen(offer, 2_100)
        tracker.onScreen(delivering, 2_500)
        tracker.onScreen(offer, 60_000)
        tracker.onClick("거절", 61_000)
        tracker.onScreen(emptyList(), 61_500)
        assertEquals(listOf(ACCEPT, REJECT), results)
    }

    /** 예전 버그: 누르자마자 화면이 바뀌어 누름보다 화면이 먼저 읽히면 거절로 셌다. */
    @Test fun screenChangeBeforeClickStillCountsAccept() {
        tracker.onScreen(offer, 0)
        tracker.onScreen(delivering, 3_000)
        tracker.onClick("수락하기", 3_010)
        tracker.onScreen(delivering, 9_000)
        assertEquals(listOf(ACCEPT), results)
    }

    /** 예전 버그: 누른 글자를 못 읽으면 사라짐 = 거절로 셌다. 이제는 세지 않는다. */
    @Test fun quickDisappearanceWithoutClickIsUnknownNotReject() {
        tracker.onScreen(offer, 0)
        tracker.onScreen(delivering, 3_000)
        tracker.onScreen(delivering, 6_000)
        assertEquals(listOf(UNKNOWN), results)
    }

    @Test fun offerLeftToExpireIsTimeout() {
        tracker.onScreen(offer, 0)
        tracker.onScreen(offer, 10_000)
        tracker.onScreen(emptyList(), 16_000)
        tracker.onScreen(emptyList(), 19_000)
        assertEquals(listOf(TIMEOUT), results)
    }

    @Test fun shortFlickerIsIgnored() {
        tracker.onScreen(offer, 0)
        tracker.onScreen(emptyList(), 1_000)
        tracker.onScreen(offer, 1_300)
        tracker.onClick("수락하기", 4_000)
        assertEquals(listOf(ACCEPT), results)
    }

    /** 예전 버그: "수락률 75%" + "원" 이 보이는 홈·배달 화면을 콜로 봤다. */
    @Test fun acceptanceRateTextIsNotAnOffer() {
        val home = listOf("오늘 수익 45,000원", "수락률 75%", "수락한 주문 3건", "1.2km")
        tracker.onScreen(home, 0)
        tracker.onScreen(emptyList(), 30_000)
        tracker.onScreen(emptyList(), 40_000)
        tracker.onClick("수락률", 41_000)
        assertEquals(emptyList<OfferTracker.Result>(), results)
    }

    @Test fun newOfferRightAfterUnresolvedOne() {
        tracker.onScreen(offer, 0)
        tracker.onScreen(emptyList(), 20_000)
        tracker.onScreen(offer, 23_000)
        tracker.onClick("수락하기", 25_000)
        assertEquals(listOf(TIMEOUT, ACCEPT), results)
    }

    @Test fun supportsConfiguredKeywordsAndIgnoresOlderEvents() {
        val custom = OfferTracker(listOf("요청"), listOf("받기"), listOf("닫기")) { results.add(it) }
        custom.onScreen(listOf("요청", "받기"), 10)
        custom.onScreen(emptyList(), 9)
        custom.onClick("받기", 10)
        assertEquals(listOf(ACCEPT), results)
    }

    @Test fun longClickTextWithAcceptCountsAccept() {
        tracker.onScreen(offer, 0)
        tracker.onClick("3,500원 2.1km 지금 바로 수락하기 남은 시간 12초", 2_000)
        assertEquals(listOf(ACCEPT), results)
    }

    @Test fun clickOnContainerWithBothButtonsIsIgnored() {
        tracker.onScreen(offer, 0)
        tracker.onClick("거절 수락하기", 2_000)
        tracker.onScreen(delivering, 3_000)
        tracker.onScreen(delivering, 6_000)
        assertEquals(listOf(UNKNOWN), results)
    }

    @Test fun afterAcceptScreenCountsAcceptWithoutClick() {
        val t = OfferTracker(afterAcceptKeywords = listOf("가게로 이동")) { results.add(it) }
        t.onScreen(offer, 0)
        t.onScreen(listOf("가게로 이동", "3,500원"), 3_000)
        t.onScreen(listOf("가게로 이동"), 9_000)
        assertEquals(listOf(ACCEPT), results)
    }
    private val waiting = listOf("콜 대기 중", "오늘 수익 45,000원", "수락률 75%", "배차 받기")
    private fun withAfter() = OfferTracker(
        afterAcceptKeywords = listOf("픽업", "가게 도착"),
        afterRejectKeywords = listOf("거절 사유"),
        afterWindowMs = 8_000,
    ) { results.add(it) }

    /** 실기기: 누른 글자가 비어 있었다. 콜 뒤 대기 화면으로 그대로 돌아가면 거절. */
    @Test fun backToSameScreenWithoutClickIsReject() {
        val t = withAfter()
        t.onScreen(waiting, 0)
        t.onScreen(offer, 1_000)
        t.onClick("", 4_000)
        t.onScreen(waiting, 4_300)
        assertEquals(listOf(REJECT), results)
        assertEquals("콜 전 화면으로 그대로 돌아감", t.lastReason)
    }

    @Test fun rejectReasonScreenIsReject() {
        val t = withAfter()
        t.onScreen(offer, 0)
        t.onScreen(listOf("거절 사유를 골라 주세요", "너무 멀어요"), 3_000)
        assertEquals(listOf(REJECT), results)
    }

    @Test fun newPickupScreenWithoutClickIsAccept() {
        val t = withAfter()
        t.onScreen(waiting, 0)
        t.onScreen(offer, 1_000)
        t.onScreen(listOf("가짜치킨 예시점", "픽업 예정 12:40", "예시구 가짜대로 123"), 4_000)
        assertEquals(listOf(ACCEPT), results)
    }

    /** 배달 중에 온 두 번째 콜을 거절하고 원래 배달 화면(픽업 글자 있음)으로 돌아가도 수락으로 세지 않는다. */
    @Test fun rejectDuringDeliveryIsNotAccept() {
        val t = withAfter()
        val current = listOf("가짜치킨 예시점", "픽업 예정 12:40", "예시구 가짜대로 123", "가게 도착")
        t.onScreen(current, 0)
        t.onScreen(offer, 1_000)
        t.onScreen(current, 4_000)
        assertEquals(listOf(REJECT), results)
    }

    @Test fun afterWindowWaitsForSlowNextScreen() {
        val t = withAfter()
        t.onScreen(offer, 0)
        t.onScreen(listOf("잠시만 기다려 주세요"), 2_000)
        t.onScreen(listOf("잠시만 기다려 주세요"), 5_000)
        t.onScreen(listOf("가게 도착 버튼"), 7_000)
        assertEquals(listOf(ACCEPT), results)
    }
}
