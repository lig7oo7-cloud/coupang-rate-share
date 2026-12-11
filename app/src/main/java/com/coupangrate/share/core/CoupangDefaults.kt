package com.coupangrate.share.core

/**
 * 쿠팡이츠 배달파트너 앱의 실제 화면 글자(2026-12-08 실기기 화면 배우기 기록)에 맞춘 기본 키워드.
 * 쉼표로 나눈다. 앱 설정에서 고칠 수 있고, 테스트도 이 값을 그대로 쓴다.
 *
 * 화면 예시:
 *  - 콜 화면: "즉시배정 / 멀티 / 상세 / 가게 / 6,200원 / 9P / … / 배달거리 1.7km (실제경로) / … / 주문 수락"
 *    거절 단추는 없었다(그냥 두면 사라짐). [주문 수락]을 눌러도 누름 글자는 비어 있었다.
 *  - 수락 뒤: "픽업 / 3TST4C(주문번호) / 가게 / 주소 / 복사 / 주문 번호 / 3TST4C / … / 배정 취소하기 / 매장 도착"
 *  - 대기: "온라인 상태입니다" ↔ "가까운 주문을 찾는 중", 오프라인: "배달을 시작해보세요 ➔"
 *  - 오프: "신규 주문을 그만 받으시겠어요?" → "그만 받기"
 *  - 배달 완료: "가게이름 배달 완료" / 금액 / "기본 수수료"
 */
object CoupangDefaults {
    const val OFFER = "즉시배정, 배달거리, 배달 요청, 새로운 주문, km, 원"
    const val ACCEPT = "수락"
    const val REJECT = "거절"
    const val AFTER_ACCEPT = "배정 취소하기, 매장찾기 팁, 매장 픽업, 매장 도착, 밀어서 픽업 완료, 주문 번호, 가게로 이동, 픽업하러, 픽업 완료, 길 안내"
    const val AFTER_REJECT = "거절 사유, 거절 이유, 거절했, 거절되었, 거절 완료"
    const val ADDR_PICKUP = "픽업, 가게, 매장, 상호"
    const val ADDR_DROP = "고객님께 배달중, 고객, 배달지, 도착지, 배달 주소, 전달"
    const val ORDER = "주문 번호, 주문번호, 주문No, 주문 No"
    const val POINT_ACC = "누적"
    const val POINT_REMAIN = "남음"
    const val DONE = "배달 완료, 배달완료"
    const val ON_SCREEN = "온라인 상태입니다, 가까운 주문을 찾는 중"
    const val OFF_SCREEN = "배달을 시작해보세요"
    const val ON_CLICK = "배달을 시작해보세요, 운행 시작, 운행시작, 배달 시작, 온, ON"
    const val OFF_CLICK = "그만 받기, 운행 종료, 운행종료, 오프, OFF"

    fun split(s: String): List<String> = s.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }

    /** 앱과 같은 설정의 판정기 (테스트·재생용). */
    fun tracker(timeoutMs: Long = 15_000, onResult: (OfferTracker.Result) -> Unit) = OfferTracker(
        offerKeywords = split(OFFER),
        acceptKeywords = split(ACCEPT),
        rejectKeywords = split(REJECT),
        afterAcceptKeywords = split(AFTER_ACCEPT),
        afterRejectKeywords = split(AFTER_REJECT),
        afterWindowMs = 8_000,
        timeoutMs = timeoutMs,
        isOrderCode = { OrderNoParser.isStandaloneCode(it) },
        onResult = onResult,
    )
}
