package com.coupangrate.share.core

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.ceil
import kotlin.math.floor

data class RateResult(
    val offered: Int,
    val accepted: Int,
    val rate: Double,
    val ifAccept: Double,
    val ifReject: Double,
    val acceptsToNextPercent: Int?,
    val nextTarget: Int?,
    val rejectsToDropPercent: Int?,
    val dropTarget: Int?,
)

private const val EPSILON = 1e-9

fun compute(lastWeekAccepted: Int, lastWeekRate: Double, accepts: Int, rejects: Int): RateResult {
    val lastWeekOffered = if (lastWeekAccepted == 0) 0 else
        floor(lastWeekAccepted / (lastWeekRate / 100) + 0.5).toInt()
    return fromCounts(lastWeekAccepted + accepts, lastWeekOffered + accepts + rejects)
}

/** 수락 건수와 받은 콜 수로 바로 계산한다 (2주 합산 계산에서 쓴다). */
fun fromCounts(accepted: Int, offered: Int): RateResult {
    val rate = if (offered == 0) 0.0 else accepted.toDouble() / offered * 100

    val floorPercent = floor(rate + EPSILON).toInt()
    val nextTarget = (floorPercent + 1).takeIf { it <= 100 }
    val dropTarget = (floorPercent - 1).takeIf { it >= 0 }
    val acceptsToNextPercent = nextTarget?.takeIf { it < 100 }?.let {
        ceil(((it - EPSILON) * offered - 100.0 * accepted) / (100 - it + EPSILON))
            .toInt().coerceAtLeast(1)
    }
    val rejectsToDropPercent = dropTarget?.takeIf { it > 0 }?.let {
        ceil(100.0 * accepted / (it + EPSILON) - offered).toInt()
    }

    return RateResult(
        offered, accepted, rate,
        roundDelta((accepted + 1.0) / (offered + 1.0) * 100 - rate),
        roundDelta(accepted / (offered + 1.0) * 100 - rate),
        acceptsToNextPercent, nextTarget, rejectsToDropPercent, dropTarget,
    )
}

private fun roundDelta(value: Double): Double =
    BigDecimal(value).setScale(2, RoundingMode.HALF_UP).toDouble()
