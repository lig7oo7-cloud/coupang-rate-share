package com.coupangrate.share.core

/**
 * 쿠팡이츠 주문번호 읽기. 예시 주문번호는 "1TST2A", "2TST3B" 처럼
 * 영문 대문자+숫자 6자리였고, "주문 번호" 글자 다음 줄이나 배달 화면에 단독으로 나왔다.
 *  - 키워드 바로 뒤(같은 글자 또는 다음 글자)의 6자리 영문/숫자
 *  - 키워드가 없으면 영문과 숫자가 섞인 6자리 글자 한 칸
 */
class OrderNoParser(
    private val keywords: List<String> = listOf("주문 번호", "주문번호", "주문No", "주문 No"),
) {
    fun parse(texts: List<String>): String? {
        val lines = texts.map { it.trim() }.filter { it.isNotEmpty() }
        for ((i, line) in lines.withIndex()) {
            for (k in keywords.filter { it.isNotBlank() }) {
                val at = line.indexOf(k, ignoreCase = true)
                if (at < 0) continue
                CODE_IN.find(line.substring(at + k.length))?.let { return it.value }
                lines.getOrNull(i + 1)?.let { next -> if (CODE_ONLY.matches(next)) return next }
            }
        }
        return lines.firstOrNull { isStandaloneCode(it) }
    }

    companion object {
        private val CODE_IN = Regex("(?<![0-9A-Za-z])[0-9A-Z]{6}(?![0-9A-Za-z])")
        private val CODE_ONLY = Regex("[0-9A-Z]{6}")

        /** 영문과 숫자가 섞인 6자리 한 칸 (예: 3TST4C). 숫자만 6자리는 키워드가 있을 때만 본다. */
        /** 화면에 보이는 서로 다른 주문번호 (배달목록 전체 화면은 여러 개라서 한 배달에 넣으면 안 된다). */
        fun allCodes(texts: List<String>): Set<String> =
            texts.map { it.trim() }.filter { isStandaloneCode(it) }.toSet()

        fun isStandaloneCode(s: String): Boolean =
            CODE_ONLY.matches(s) && s.any { it.isDigit() } && s.any { it.isLetter() }
    }
}

/** 포인트 화면에서 읽은 값. */
data class PointInfo(val accumulated: Int?, val remaining: Int?, val needed: Int?, val raw: String)

/**
 * 쿠팡 리워드 포인트 읽기. 실제 화면 글자:
 *  - 리워드 프로그램 탭: "4000P 필요", "3000P 누적", "50P 남음"
 *  - 홈(온라인·오프라인 모두): "골드 유지 도전 중", "50P 남음"
 * 콜 화면의 "9P"(이 콜로 받는 포인트)는 키워드가 없어서 잡지 않는다.
 */
class PointParser(
    private val accumulatedKeywords: List<String> = listOf("누적"),
    private val remainingKeywords: List<String> = listOf("남음"),
    private val neededKeywords: List<String> = listOf("필요"),
) {
    fun parse(texts: List<String>): PointInfo? {
        val lines = texts.map { it.trim() }.filter { it.isNotEmpty() }
        val acc = find(lines, accumulatedKeywords)
        val rem = find(lines, remainingKeywords)
        val need = find(lines, neededKeywords)
        if (acc == null && rem == null) return null
        val raw = listOfNotNull(acc?.second, rem?.second, need?.second).joinToString(" / ")
        return PointInfo(acc?.first, rem?.first, need?.first, raw)
    }

    private fun find(lines: List<String>, keywords: List<String>): Pair<Int, String>? {
        for (line in lines) {
            for (k in keywords.filter { it.isNotBlank() }) {
                if (!line.contains(k)) continue
                POINT.find(line)?.let { m -> m.groupValues[1].replace(",", "").toIntOrNull()?.let { return it to line } }
            }
        }
        return null
    }

    companion object {
        val POINT = Regex("(?<![0-9,.])([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)\\s*P(?![A-Za-z])")
    }
}

/**
 * 화면 상태 글자의 예:
 *  - 온라인: "온라인 상태입니다", "가까운 주문을 찾는 중"
 *  - 오프라인: "배달을 시작해보세요 ➔"
 *  - 오프 확인 창: "신규 주문을 그만 받으시겠어요?" + "그만 받기"
 *  - 배달 완료 화면: "가짜 커틀릿 배달 완료" (가게 이름 + 배달 완료) 다음에 금액
 *    ("배달 완료 사진", "배달 완료 후 인증 사진을…" 은 사진 단계라 완료가 아니다)
 */
object ScreenMarks {
    private val NOT_STORE = listOf("밀어서", "밀어서 픽업", "다음", "확인")

    fun hasAny(texts: List<String>, keywords: List<String>) =
        texts.any { t -> keywords.any { it.isNotBlank() && t.contains(it) } }

    /** "가게이름 배달 완료" 모양이면 가게 이름을, 아니면 null. */
    fun deliveredStore(texts: List<String>, doneWords: List<String>): String? {
        for (t in texts.map { it.trim() }) {
            for (w in doneWords.filter { it.isNotBlank() }) {
                if (!t.endsWith(w) || t.length <= w.length + 1) continue
                val name = t.removeSuffix(w).trim()
                // "밀어서 배달 완료" 는 완료 단추(밀기)이지 완료 화면이 아니다.
                if (NOT_STORE.any { name == it || name.startsWith("$it ") || name.endsWith(" $it") }) continue
                return name
            }
        }
        return null
    }
}

/** 묶음 콜 안의 주문 하나. */
data class BundleOrder(val store: String, val fee: Int?, val points: Int?)

/**
 * 묶음(멀티) 콜 읽기. 묶음 콜 화면의 예:
 *   "즉시배정 / 멀티 / 상세 / 합계금액 / 합계P / … / 주문 3건 / 배달거리 4.9km /
 *    가게A / 금액A / 포인트A / 가게B / 금액B / 포인트B / 가게C / 금액C / 포인트C / 주문 수락"
 * 콜 하나에 주문이 여러 건 들어 있고, 수락도 한 번이다.
 */
object BundleParser {
    private val COUNT = Regex("주문\\s*(\\d+)\\s*건")
    private val FEE = Regex("^([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)\\s*원$")
    private val PTS = Regex("^([0-9]+)\\s*P$")

    /** 주문 2건 이상인 묶음 콜이면 주문 목록, 아니면 null. */
    fun parse(texts: List<String>): List<BundleOrder>? {
        val lines = texts.map { it.trim() }.filter { it.isNotEmpty() }
        val ci = lines.indexOfFirst { COUNT.containsMatchIn(it) }
        if (ci < 0) return null
        val n = COUNT.find(lines[ci])!!.groupValues[1].toInt()
        if (n < 2) return null
        var i = ci + 1
        if (i < lines.size && lines[i].contains("배달거리")) i++
        val out = mutableListOf<BundleOrder>()
        while (i < lines.size && out.size < n) {
            val name = lines[i]
            if (name.contains("수락") || FEE.matches(name) || PTS.matches(name)) break
            val fee = lines.getOrNull(i + 1)?.let { FEE.find(it)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull() }
            var next = i + 1 + (if (fee != null) 1 else 0)
            val pts = lines.getOrNull(next)?.let { PTS.find(it)?.groupValues?.get(1)?.toIntOrNull() }
            if (pts != null) next++
            out += BundleOrder(name, fee, pts)
            i = next
        }
        return out.takeIf { it.size >= 2 }
    }
}
