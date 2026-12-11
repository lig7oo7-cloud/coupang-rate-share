package com.coupangrate.share.core

/**
 * 콜 화면이 떴다가 사라지는 것과 버튼 누름을 보고 수락·거절을 센다.
 *
 * 예전 판의 잘못:
 *  1) 콜 화면이 사라지기만 하면 무조건 "거절"로 셌다. 수락을 눌러 화면이 바로 바뀌거나
 *     누른 글자를 못 읽으면, 수락이 거절로 세어져 수락률이 거꾸로 내려갔다.
 *  2) "수락" 글자가 들어간 아무 글(수락률, 수락한 주문 …)과 "원"·"km" 만 보여도 콜 화면으로 봤다.
 *     그래서 배달 중 화면이나 홈 화면을 콜로 착각하고, 그 화면을 벗어날 때 거절을 더했다.
 *
 * 지금 규칙:
 *  - 수락 버튼은 짧은 글자(버튼 모양)이고 "수락률" 같은 말이 아니어야 한다.
 *  - 화면이 사라져도 [goneGraceMs] 동안은 기다린다. 그 사이 누름이 들어오면 그 누름으로 정한다.
 *  - 누름 없이 사라진 콜은 [timeoutMs] 이상 떠 있었을 때만 "시간 초과 거절"로 센다.
 *    그보다 짧게 떠 있다 사라지면 결과를 모르는 것이므로 세지 않고 UNKNOWN 으로 알린다.
 */
class OfferTracker(
    private val offerKeywords: List<String> = listOf("배달 요청", "새로운 주문", "km", "원"),
    private val acceptKeywords: List<String> = listOf("수락"),
    private val rejectKeywords: List<String> = listOf("거절"),
    /** 콜이 사라진 직후 이 글자가 보이면 수락한 것으로 본다 (누름을 못 읽었을 때 대비). */
    private val afterAcceptKeywords: List<String> = emptyList(),
    /** 콜이 사라진 직후 이 글자가 보이면 거절한 것으로 본다 (거절 사유 화면 등). */
    private val afterRejectKeywords: List<String> = emptyList(),
    private val notButtonWords: List<String> = DEFAULT_NOT_BUTTON,
    private val goneGraceMs: Long = 2_000,
    private val timeoutMs: Long = 20_000,
    /** 콜이 사라진 뒤 다음 화면 글자로 판정을 기다리는 시간. */
    private val afterWindowMs: Long = goneGraceMs,
    /**
     * 콜이 사라진 뒤 새로 보인 글자가 주문번호 모양이면 수락으로 본다.
     * 예시: [주문 수락]을 누르면 누름 글자는 비어 있고, 곧바로 "픽업 / 3TST4C / 가게 이름 / 주소…" 화면이 떴다.
     */
    private val isOrderCode: (String) -> Boolean = { false },
    private val onResult: (Result) -> Unit,
) {
    enum class Result { ACCEPT, REJECT, TIMEOUT, UNKNOWN }

    private enum class State { IDLE, ACTIVE, RESOLVED }

    private var state = State.IDLE
    private var shownAt = 0L
    private var goneAt: Long? = null
    private var lastEventTimeMs = Long.MIN_VALUE
    /** 콜이 뜨기 직전 화면 (수락 뒤 화면과 비교용). */
    private var beforeOffer: Set<String> = emptySet()
    private var lastPlain: Set<String> = emptySet()
    /** 최근 콜이 아닌 화면 3개 (화면이 반만 읽힐 때가 있어 합쳐서 '콜 전 화면'으로 쓴다). */
    private val recentPlain = ArrayDeque<Set<String>>()
    /** 이미 본 주문번호 (진행 중 배달의 번호를 새 주문으로 착각하지 않게). */
    private val seenCodes = LinkedHashSet<String>()

    /** 마지막 판정의 근거 (기록용). */
    var lastReason: String = ""
        private set

    /** 콜 화면인지: 버튼 모양의 수락 글자 + 콜 글자. */
    fun isOfferScreen(texts: List<String>): Boolean =
        texts.any { isAcceptButton(it) } && texts.any { matches(it, offerKeywords) }

    fun onScreen(texts: List<String>, timeMs: Long) {
        if (timeMs < lastEventTimeMs) return
        lastEventTimeMs = timeMs

        if (isOfferScreen(texts)) {
            when (state) {
                State.IDLE -> { beforeOffer = recentPlain.flatten().toSet(); start(timeMs) }
                State.ACTIVE -> {
                    val g = goneAt
                    if (g != null && timeMs - g >= goneGraceMs) {
                        // 앞 콜은 끝났고 새 콜이 왔다.
                        finishUnresolved(g)
                        beforeOffer = recentPlain.flatten().toSet()
                        start(timeMs)
                    } else {
                        goneAt = null // 잠깐 깜빡였던 것
                    }
                }
                State.RESOLVED -> Unit // 누른 뒤 같은 화면이 잠시 남아 있는 것
            }
        } else {
            val now = texts.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            when (state) {
                State.IDLE -> Unit
                State.RESOLVED -> state = State.IDLE
                State.ACTIVE -> {
                    val g = goneAt
                    val inWindow = g == null || timeMs - g < afterWindowMs
                    // 콜 전 화면에 없던 글자만 본다 (배달 중에 다른 콜을 거절하고 원래 배달 화면으로
                    // 돌아온 것을 수락으로 착각하지 않게).
                    val newTexts = now.filter { it !in beforeOffer }
                    val newOrder = newTexts.firstOrNull { isOrderCode(it) && it !in seenCodes }
                    val acceptHit = newTexts.firstOrNull { matches(it, afterAcceptKeywords) }
                    val rejectHit = now.firstOrNull { matches(it, afterRejectKeywords) }
                    when {
                        inWindow && rejectHit != null -> resolve(Result.REJECT, "콜 뒤 화면에 거절 글자: $rejectHit")
                        inWindow && newOrder != null -> resolve(Result.ACCEPT, "콜 뒤 새 주문번호: $newOrder")
                        inWindow && acceptHit != null -> resolve(Result.ACCEPT, "콜 뒤 새 화면에 수락 글자: $acceptHit")
                        inWindow && beforeOffer.size >= 3 && similarity(now, beforeOffer) >= SAME_SCREEN ->
                            resolve(Result.REJECT, "콜 전 화면으로 그대로 돌아감")
                        g == null -> goneAt = timeMs
                        timeMs - g >= afterWindowMs -> {
                            finishUnresolved(g)
                            state = State.IDLE
                        }
                    }
                }
            }
            lastPlain = now
            if (state != State.ACTIVE) {
                recentPlain.addLast(now)
                while (recentPlain.size > 3) recentPlain.removeFirst()
            }
            now.filter { isOrderCode(it) }.forEach { seenCodes += it }
            while (seenCodes.size > 50) seenCodes.remove(seenCodes.first())
        }
    }

    fun onClick(text: String, timeMs: Long) {
        if (timeMs < lastEventTimeMs) return
        lastEventTimeMs = timeMs
        if (state != State.ACTIVE) return
        val g = goneAt
        if (g != null && timeMs - g >= goneGraceMs) return

        val t = text.trim()
        val hasReject = matches(t, rejectKeywords)
        val hasAccept = matches(t, acceptKeywords) && notButtonWords.none { t.contains(it) && it != "%" }
        val result = when {
            hasReject && hasAccept -> return // 두 버튼을 감싼 큰 칸을 누른 것: 판단 못 함
            hasReject -> Result.REJECT
            hasAccept -> Result.ACCEPT
            else -> return
        }
        state = State.RESOLVED
        goneAt = null
        lastReason = "누른 글자: $t"
        onResult(result)
    }

    private fun resolve(r: Result, reason: String) {
        state = State.IDLE
        goneAt = null
        lastReason = reason
        onResult(r)
    }

    private fun similarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.count { it in b }
        return inter.toDouble() / (a.size + b.size - inter)
    }

    private fun start(timeMs: Long) {
        state = State.ACTIVE
        shownAt = timeMs
        goneAt = null
    }

    private fun finishUnresolved(goneTime: Long) {
        goneAt = null
        val timeout = goneTime - shownAt >= timeoutMs
        lastReason = if (timeout) "콜이 ${(goneTime - shownAt) / 1000}초 떠 있다 누름 없이 사라짐"
            else "누름도 못 읽고 다음 화면으로도 판단 못 함"
        onResult(if (timeout) Result.TIMEOUT else Result.UNKNOWN)
    }

    private fun isAcceptButton(text: String): Boolean {
        val t = text.trim()
        if (t.length > MAX_BUTTON_LEN) return false
        if (matches(t, rejectKeywords)) return false
        if (notButtonWords.any { t.contains(it) }) return false
        return matches(t, acceptKeywords)
    }

    private fun matches(text: String, keywords: List<String>): Boolean =
        keywords.any { it.isNotBlank() && text.contains(it, ignoreCase = true) }

    companion object {
        const val MAX_BUTTON_LEN = 20
        const val SAME_SCREEN = 0.8
        val DEFAULT_NOT_BUTTON = listOf("수락률", "수락율", "수락한", "수락된", "수락됨", "수락 완료", "수락완료", "%")
    }
}
