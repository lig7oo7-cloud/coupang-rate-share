package com.coupangrate.share

import com.coupangrate.share.core.GpsPoint
import com.coupangrate.share.core.OfferParser
import com.coupangrate.share.core.TripMath
import kotlin.math.roundToInt

/** Codex 가 만든 순수 로직(OfferParser, TripMath)을 앱 모양에 맞춰 부르는 곳. */
object CoreBridge {
    fun parser(store: Store): OfferParser {
        val units = Store.splitKeywords(store.feeKeywords).ifEmpty { listOf("원") }
            .joinToString("|") { Regex.escape(it) }
        val num = "([0-9]+(?:,[0-9]{3})*)"
        val fee = Regex("""₩\s*$num(?:[ \t]*(?:$units))?|(?<![\d,.])$num[ \t]*(?:$units)""")
        return OfferParser(
            feeRegex = fee,
            pickupKeywords = Store.splitKeywords(store.pickupKeywords),
            dropKeywords = Store.splitKeywords(store.dropKeywords),
            totalKeywords = Store.splitKeywords(store.totalKeywords),
        )
    }

    fun parse(parser: OfferParser, texts: List<String>, timeMs: Long): OfferSnapshot {
        val o = parser.parse(texts)
        return OfferSnapshot(o.fee, o.distanceKm, o.pickupKm, o.dropKm, o.rawFeeText, o.rawDistText, timeMs,
            bundle = com.coupangrate.share.core.BundleParser.parse(texts))
    }

    fun drivenKm(points: List<GeoPoint>): Double =
        TripMath.distanceKm(points.map { GpsPoint(it.lat, it.lon, it.accuracyM.toDouble(), it.timeMs) })

    fun wonPerKm(fee: Int?, km: Double?): Int? =
        TripMath.compare(fee, km, null).offeredWonPerKm?.roundToInt()

    /** (실제 - 쿠팡) km 와 % . 실제가 더 길면 양수. */
    fun diff(coupangKm: Double?, realKm: Double?): Pair<Double, Double?>? {
        val c = TripMath.compare(null, coupangKm, realKm)
        return c.differenceKm?.let { it to c.differencePercent }
    }

    /** 예: "4,200원 · 2.3km · 1,826원/km" */
    fun offerLine(o: OfferSnapshot): String {
        val parts = mutableListOf<String>()
        o.bundle?.let { parts += "📦묶음 ${it.size}건" }
        o.fee?.let { parts += TripRepo.won(it) + "원" }
        o.distanceKm?.let { parts += TripRepo.km(it) + "km" }
        wonPerKm(o.fee, o.distanceKm)?.let { parts += TripRepo.won(it) + "원/km" }
        return parts.joinToString(" · ")
    }

    /** 묶음 콜의 가게별 금액 한 줄 (예: "가게A 8,258 · 가게B 4,806"). */
    fun bundleLine(o: OfferSnapshot): String? = o.bundle?.joinToString(" · ") { b ->
        b.store.take(8) + (b.fee?.let { " " + TripRepo.won(it) } ?: "")
    }
}
