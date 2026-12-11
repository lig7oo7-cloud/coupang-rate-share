package com.coupangrate.share.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 수락 뒤 취소 (가짜 화면 글자 — 실기기 취소 화면은 아직 못 봄). */
class CancelTest {
    private val kw = CoupangDefaults.split(CancelDetector.DEFAULT_KEYWORDS)

    @Test fun pickupScreenButtonIsNotACancel() {
        val pickup = listOf("픽업", "5TST6E", "가짜김밥", "서울 관악구 가짜로 1", "복사", "주문 번호", "5TST6E",
            "문제 해결", "배정 취소하기", "매장 도착")
        assertNull(CancelDetector.detect(pickup, kw))
        assertFalse(CancelDetector.mentionsCancel(pickup))
    }

    @Test fun reasonListAloneIsNotACancel() {
        val reasons = listOf("배정 취소 사유를 선택해주세요", "조리가 지연되고 있어요", "기타", "취소하기")
        assertNull(CancelDetector.detect(reasons, kw))
        assertTrue(CancelDetector.mentionsCancel(reasons))
        assertEquals(CancelDetector.REASON_COOKING, CancelDetector.reason(reasons))
    }

    @Test fun finishedCancelIsDetected() {
        assertEquals("주문이 취소되었습니다", CancelDetector.detect(listOf("주문이 취소되었습니다", "확인"), kw))
        assertEquals("배정이 취소되었어요", CancelDetector.detect(listOf("배정이 취소되었어요"), kw))
        assertEquals(CancelDetector.REASON_OTHER, CancelDetector.reason(listOf("주문이 취소되었습니다")))
    }

    @Test fun completionRateExcludesCancels() {
        assertEquals(95.0, CancelDetector.completionRate(20, 1)!!, 1e-9)
        assertNull(CancelDetector.completionRate(0, 0))
    }

    @Test fun canceledOrderStaysAcceptedInRate() {
        // 취소는 수락률 계산에 손대지 않는다: 지난주 90/100 + 이번주 10/10 (그중 1건 취소) → 100/110
        val r = WeekCalc.result(WeekCalc.Counts(90, 10), WeekCalc.Counts(10, 0))
        assertEquals(100, r.accepted)
        assertEquals(110, r.offered)
    }
}
