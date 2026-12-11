package com.coupangrate.share.core

/**
 * 수락한 뒤 취소된 주문 알아채기.
 * 주의: 취소 메뉴의 글자는 쿠팡 앱 버전에 따라 다를 수 있다.
 * 픽업 화면마다 있는 "배정 취소하기" 단추 글자는 취소가 아니다.
 * 취소 사유를 고르는 화면(사유 목록)만으로는 취소하지 않는다 — 고르다 그만둘 수 있어서.
 * "취소되었습니다", "주문이 취소" 처럼 취소가 끝났다는 글자가 보일 때만 취소로 본다.
 */
object CancelDetector {
    const val DEFAULT_KEYWORDS = "취소되었습니다, 취소됐습니다, 취소 완료, 주문이 취소, 배달이 취소, 배정이 취소, 취소된 주문"
    const val REASON_COOKING = "조리 지연 (5분 넘게 기다림)"
    const val REASON_OTHER = "기타"

    /** 늘 보이는 단추·안내라서 취소로 보지 않는 글자. */
    private val NOT_CANCEL = listOf("배정 취소하기", "취소하기", "취소 사유를", "사유를 선택")

    /** 취소가 끝났다는 글자가 있으면 그 글자, 없으면 null. */
    fun detect(texts: List<String>, keywords: List<String>): String? =
        texts.map { it.trim() }.firstOrNull { t ->
            t.isNotEmpty() && NOT_CANCEL.none { t == it } &&
                keywords.any { k -> k.isNotBlank() && t.contains(k) }
        }

    /** 화면에 '취소' 글자가 있는지 (기록 남기기용, 늘 있는 "배정 취소하기" 단추는 뺀다). */
    fun mentionsCancel(texts: List<String>): Boolean =
        texts.any { t -> t.contains("취소") && t.trim() != "배정 취소하기" }

    /** 화면 글자로 취소 이유 짐작: 조리 지연 / 기타. */
    fun reason(texts: List<String>): String =
        if (texts.any { (it.contains("조리") && (it.contains("지연") || it.contains("늦") || it.contains("대기"))) })
            REASON_COOKING else REASON_OTHER

    /**
     * 완료율(참고) = 끝까지 배달한 주문 / 수락한 주문. 취소는 완료가 아니다.
     * 주문이 없으면 null.
     */
    fun completionRate(orders: Int, canceled: Int): Double? =
        if (orders <= 0) null else (orders - canceled).coerceAtLeast(0) * 100.0 / orders
}
