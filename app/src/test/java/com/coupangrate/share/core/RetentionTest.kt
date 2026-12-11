package com.coupangrate.share.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class RetentionTest {
    private val tz = TimeZone.getTimeZone("Asia/Seoul")

    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0) = Calendar.getInstance(tz).apply {
        clear(); set(y, mo - 1, d, h, mi, 0)
    }.timeInMillis

    @Test fun threeDaysIsDefaultAndClamped() {
        assertEquals(3, Retention.DEFAULT_DAYS)
        assertEquals(1, Retention.clampDays(0))
        assertEquals(7, Retention.clampDays(30))
    }

    @Test fun expiresAfterExactly72Hours() {
        val now = ms(2026, 12, 11, 12)
        assertFalse(Retention.expired(ms(2026, 12, 8, 12, 1), now, 3))
        assertTrue(Retention.expired(ms(2026, 12, 8, 11, 59), now, 3))
        assertFalse(Retention.expired(ms(2026, 12, 5, 13), now, 7))
    }

    @Test fun logKeepsOnlyRecentEntriesWithTheirLines() {
        val log = "12-07 10:00:00.000 [화면] 옛날\n  · 가짜로 1\n  · 1TST2A\n" +
            "12-09 09:00:00.000 [알림] 남김\n" +
            "12-10 08:00:00.000 [콜 화면] 글자 2개\n  · 6,000원\n  · 주문 수락\n"
        val kept = Retention.filterLog(log, ms(2026, 12, 11, 12), 3, tz)
        assertEquals(
            "12-09 09:00:00.000 [알림] 남김\n12-10 08:00:00.000 [콜 화면] 글자 2개\n  · 6,000원\n  · 주문 수락\n",
            kept,
        )
    }

    @Test fun diagFormatWithoutMillisAndYearBoundary() {
        // 1월 1일에 본 12월 31일 기록은 작년 것이다 (내년으로 잘못 읽어 영원히 남지 않게).
        val now = ms(2027, 1, 1, 9)
        val log = "12-31 23:00:00 세기 서비스 연결됨\n12-20 10:00:00 오래된 줄\n"
        assertEquals("12-31 23:00:00 세기 서비스 연결됨\n", Retention.filterLog(log, now, 3, tz))
    }

    @Test fun headerlessOldLinesAreDropped() {
        assertEquals("", Retention.filterLog("  · 시각 없는 줄\n", ms(2026, 12, 11, 12), 3, tz))
        assertEquals("", Retention.filterLog("", ms(2026, 12, 11, 12), 3, tz))
    }

    @Test fun searchIgnoresSpacesAndCase() {
        assertTrue(Retention.matches("가짜로 7길", "서울 관악구 가짜로7길 12", null))
        assertTrue(Retention.matches("1tst", null, "1TST2A"))
        assertFalse(Retention.matches("없는주소", "서울 관악구 가짜로7길 12", "1TST2A"))
        assertTrue(Retention.matches("", null))
    }

    @Test fun purgeOnlyOldFinishedWithoutNote() {
        val now = ms(2026, 12, 12, 12)
        val old = ms(2026, 12, 9, 11)      // 3일(72시간)보다 오래됨
        val recent = ms(2026, 12, 9, 13)   // 아직 3일 안 됨
        val items = listOf(
            Retention.Item(1, null, old, open = false, hasNote = false),   // 지움
            Retention.Item(2, null, old, open = false, hasNote = true),    // 메모·사진 있음 → 남김
            Retention.Item(3, null, recent, open = false, hasNote = false), // 기간 안 → 남김
            Retention.Item(4, null, old, open = true, hasNote = false),    // 진행 중 → 남김
            // 묶음: 한 건이라도 메모·사진이 있으면 묶음 전체를 남긴다
            Retention.Item(10, 10, old, open = false, hasNote = false),
            Retention.Item(11, 10, old, open = false, hasNote = true),
            // 묶음: 모두 없으면 묶음 전체를 지운다
            Retention.Item(20, 20, old, open = false, hasNote = false),
            Retention.Item(21, 20, old, open = false, hasNote = false),
        )
        assertEquals(setOf(1L, 20L, 21L), Retention.purgeIds(items, now, 3))
    }
}
