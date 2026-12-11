package com.coupangrate.share.core

/**
 * 주소에서 '구'(없으면 군·시)를 뽑아, 시간대별로 어느 동네에서 몇 건 했는지 센다.
 * 예: "서울특별시 관악구 가짜로 1" → "관악구", "성남시 분당구 …" → "분당구", "부천시 …" → "부천시".
 */
object District {
    private val GU = Regex("^[가-힣]{1,4}구$")
    private val GUN = Regex("^[가-힣]{1,4}군$")
    private val SI = Regex("^[가-힣]{1,4}시$")

    fun of(addr: String?): String? {
        if (addr.isNullOrBlank()) return null
        val tokens = addr.trim().split(Regex("\\s+"))
        tokens.firstOrNull { GU.matches(it) }?.let { return it }
        tokens.firstOrNull { GUN.matches(it) }?.let { return it }
        return tokens.firstOrNull { SI.matches(it) && !it.endsWith("특별시") && !it.endsWith("광역시") &&
            !it.endsWith("자치시") }
    }

    /** 배달 한 건: 시(0~23), 동네(모르면 null), 금액. */
    data class Visit(val hour: Int, val district: String?, val fee: Int?)

    data class Summary(
        /** 색을 줄 동네 (건수 많은 순, 나머지는 OTHER, 모르면 UNKNOWN). */
        val districts: List<String>,
        /** 시 → (동네 → 건수). */
        val byHour: Map<Int, Map<String, Int>>,
        val count: Map<String, Int>,
        val fee: Map<String, Int>,
    ) {
        val maxPerHour get() = byHour.values.maxOfOrNull { it.values.sum() } ?: 0
        val hours get() = byHour.keys.sorted()
    }

    const val OTHER = "기타"
    const val UNKNOWN = "주소 없음"

    fun summarize(visits: List<Visit>, maxColors: Int = 5): Summary {
        val raw = visits.map { it.district ?: UNKNOWN }
        val top = raw.filter { it != UNKNOWN }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(maxColors).map { it.key }.toSet()
        fun label(d: String) = if (d == UNKNOWN || d in top) d else OTHER
        val byHour = HashMap<Int, HashMap<String, Int>>()
        val count = LinkedHashMap<String, Int>()
        val fee = LinkedHashMap<String, Int>()
        visits.forEachIndexed { i, v ->
            val d = label(raw[i])
            val h = byHour.getOrPut(v.hour) { HashMap() }
            h[d] = (h[d] ?: 0) + 1
            count[d] = (count[d] ?: 0) + 1
            fee[d] = (fee[d] ?: 0) + (v.fee ?: 0)
        }
        val order = count.keys.sortedWith(compareBy<String>({ it == UNKNOWN }, { it == OTHER }, { -(count[it] ?: 0) }))
        return Summary(order, byHour, count, fee)
    }
}
