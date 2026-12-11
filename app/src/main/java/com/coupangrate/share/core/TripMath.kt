package com.coupangrate.share.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class GpsPoint(
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Double,
    val timeMs: Long,
)

data class TripComparison(
    val offeredWonPerKm: Double?,
    val actualWonPerKm: Double?,
    val differenceKm: Double?,
    val differencePercent: Double?,
)

object TripMath {
    private const val EARTH_RADIUS_KM = 6371.0088
    private const val MAX_ACCURACY_M = 50.0
    private const val MAX_SPEED_KMH = 150.0

    fun distanceKm(points: List<GpsPoint>): Double {
        var previous: GpsPoint? = null
        var total = 0.0
        for (point in points) {
            if (point.latitude !in -90.0..90.0 || point.longitude !in -180.0..180.0 ||
                point.accuracyM !in 0.0..MAX_ACCURACY_M
            ) continue

            val anchor = previous
            if (anchor != null) {
                if (point.timeMs <= anchor.timeMs) continue
                val elapsedHours = (point.timeMs.toDouble() - anchor.timeMs) / 3_600_000
                val segment = haversineKm(anchor, point)
                if (segment > MAX_SPEED_KMH * elapsedHours) continue
                total += segment
            }
            previous = point
        }
        return total
    }

    // Positive difference means the actual drive was longer.
    fun compare(fee: Int?, offeredKm: Double?, actualKm: Double?): TripComparison {
        val offered = offeredKm?.takeIf { it.isFinite() && it >= 0 }
        val actual = actualKm?.takeIf { it.isFinite() && it >= 0 }
        val difference = if (offered != null && actual != null) actual - offered else null
        val offeredDivisor = offered?.takeIf { it > 0 }
        val actualDivisor = actual?.takeIf { it > 0 }
        return TripComparison(
            offeredWonPerKm = if (fee != null && offeredDivisor != null) fee / offeredDivisor else null,
            actualWonPerKm = if (fee != null && actualDivisor != null) fee / actualDivisor else null,
            differenceKm = difference,
            differencePercent = if (difference != null && offeredDivisor != null)
                difference / offeredDivisor * 100 else null,
        )
    }

    private fun haversineKm(from: GpsPoint, to: GpsPoint): Double {
        val fromLat = Math.toRadians(from.latitude)
        val toLat = Math.toRadians(to.latitude)
        val halfLat = (toLat - fromLat) / 2
        val halfLon = Math.toRadians(to.longitude - from.longitude) / 2
        val a = sin(halfLat) * sin(halfLat) + cos(fromLat) * cos(toLat) * sin(halfLon) * sin(halfLon)
        return 2 * EARTH_RADIUS_KM * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
}
