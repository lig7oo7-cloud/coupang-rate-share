package com.coupangrate.share.core

data class OfferInfo(
    val fee: Int?,
    val distanceKm: Double?,
    val pickupKm: Double?,
    val dropKm: Double?,
    val rawFeeText: String?,
    val rawDistText: String?,
)

class OfferParser(
    // Fee group 1 or 2 contains the amount. Distance groups 1 and 2 contain value and unit.
    private val feeRegex: Regex = Regex("""₩\s*([0-9]+(?:,[0-9]{3})*)(?:[ \t]*원)?|(?<![\d,.])([0-9]+(?:,[0-9]{3})*)[ \t]*원"""),
    private val distanceRegex: Regex = Regex("""(?<![\d.,])([0-9]+(?:\.[0-9]+)?)[ \t]*(km|m)(?![a-z])""", RegexOption.IGNORE_CASE),
    private val pickupKeywords: List<String> = listOf("픽업", "가게"),
    private val dropKeywords: List<String> = listOf("배달", "고객"),
    private val totalKeywords: List<String> = listOf("총"),
) {
    private enum class Kind { TOTAL, PICKUP, DROP }

    private data class Distance(val km: Double, val raw: String, val kind: Kind?)

    fun parse(texts: List<String>): OfferInfo {
        val screen = texts.filter { it.isNotBlank() }.joinToString("\n")
        val fee = feeRegex.findAll(screen).mapNotNull { match ->
            val digits = match.groupValues.drop(1).firstOrNull { it.isNotEmpty() }
            digits?.replace(",", "")?.toIntOrNull()?.let { it to match.value }
        }.maxByOrNull { it.first }

        val matches = distanceRegex.findAll(screen).toList()
        val distances = matches.mapIndexedNotNull { index, match ->
            val value = match.groups[1]?.value?.toDoubleOrNull() ?: return@mapIndexedNotNull null
            if (!value.isFinite() || value < 0) return@mapIndexedNotNull null
            val km = when (match.groups[2]?.value?.lowercase()) {
                "km" -> value
                "m" -> value / 1000
                else -> return@mapIndexedNotNull null
            }
            val previousEnd = matches.getOrNull(index - 1)?.range?.last?.plus(1) ?: 0
            val lineStart = screen.lastIndexOf('\n', match.range.first - 1) + 1
            val nearbyPrefix = screen.substring(maxOf(previousEnd, lineStart), match.range.first)
            val lineEnd = screen.indexOf('\n', match.range.last + 1).let {
                if (it == -1) screen.length else it
            }
            val nextStart = matches.getOrNull(index + 1)?.range?.first ?: screen.length
            val suffix = if (nextStart >= lineEnd) screen.substring(match.range.last + 1, lineEnd) else ""
            val previousLine = if (lineStart > previousEnd && nearbyPrefix.isBlank()) {
                val previousLineStart = screen.lastIndexOf('\n', lineStart - 2) + 1
                screen.substring(maxOf(previousEnd, previousLineStart), lineStart - 1).trim()
            } else ""
            val kind = kindNearEnd(nearbyPrefix) ?: kindNearEnd(suffix)
                ?: kindNearEnd(previousLine)
            Distance(km, match.value, kind)
        }
        val pickup = distances.firstOrNull { it.kind == Kind.PICKUP }
        val drop = distances.firstOrNull { it.kind == Kind.DROP }
        val total = distances.firstOrNull { it.kind == Kind.TOTAL } ?: distances.singleOrNull()
        val segments = if (pickup != null && drop != null) listOf(pickup, drop) else emptyList()

        return OfferInfo(
            fee = fee?.first,
            distanceKm = total?.km ?: segments.takeIf { it.isNotEmpty() }?.sumOf { it.km },
            pickupKm = pickup?.km,
            dropKm = drop?.km,
            rawFeeText = fee?.second,
            rawDistText = total?.raw ?: segments.takeIf { it.isNotEmpty() }
                ?.joinToString(" + ") { it.raw },
        )
    }

    private fun kindNearEnd(text: String): Kind? {
        if (lastKeywordIndex(text, totalKeywords) >= 0) return Kind.TOTAL
        val pickup = lastKeywordIndex(text, pickupKeywords)
        val drop = lastKeywordIndex(text, dropKeywords)
        return when {
            pickup > drop -> Kind.PICKUP
            drop >= 0 -> Kind.DROP
            else -> null
        }
    }

    private fun lastKeywordIndex(text: String, keywords: List<String>): Int =
        keywords.filter { it.isNotBlank() }
            .maxOfOrNull { text.lastIndexOf(it, ignoreCase = true) } ?: -1

    companion object {
        fun parse(texts: List<String>): OfferInfo = OfferParser().parse(texts)
    }
}
