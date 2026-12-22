package com.faire.catalogs.pricing_parity.downrank.service

import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankBadRunGuardTrippedMetric.Reason

internal data class PricingDownrankBadRunGuardConfig(
    val maxChangedProducts: Long,
    val maxChangePercent: Long,
    val minBaselineForPercentGuard: Long,
    val maxInitialActiveProducts: Long,
) {
    init {
        require(maxChangedProducts >= 0L) {
            "maxChangedProducts must be non-negative: $maxChangedProducts"
        }
        require(maxChangePercent >= 0L) {
            "maxChangePercent must be non-negative: $maxChangePercent"
        }
        require(minBaselineForPercentGuard >= 1L) {
            "minBaselineForPercentGuard must be at least 1: $minBaselineForPercentGuard"
        }
        require(maxInitialActiveProducts >= 0L) {
            "maxInitialActiveProducts must be non-negative: $maxInitialActiveProducts"
        }
    }
}

internal sealed interface PricingDownrankBadRunGuardEvaluation {
    data object Allowed : PricingDownrankBadRunGuardEvaluation

    data class Tripped(
        val reason: Reason,
        val previousActiveCount: Int,
        val nextActiveCount: Int,
        val addedCount: Int,
        val removedCount: Int,
        val changedCount: Int,
        val changePercent: Double?,
    ) : PricingDownrankBadRunGuardEvaluation
}

/**
 * Guards against anomalous full-set downrank runs before writing CockroachDB or DynamoDB.
 *
 * When bootstrapping from an empty initial state (`previousActiveCount == 0`), steady-state delta
 * thresholds do not apply so normal first-run scale cannot permanently deadlock the guard; instead,
 * [PricingDownrankBadRunGuardConfig.maxInitialActiveProducts] caps runaway first-run bugs while
 * ensuring empty initial state cannot silently clear active rows.
 */
internal object PricingDownrankBadRunGuard {
    fun evaluate(
        previousActiveCount: Int,
        nextActiveCount: Int,
        addedCount: Int,
        removedCount: Int,
        config: PricingDownrankBadRunGuardConfig,
    ): PricingDownrankBadRunGuardEvaluation {
        require(previousActiveCount >= 0) {
            "previousActiveCount must be non-negative: $previousActiveCount"
        }
        require(nextActiveCount >= 0) {
            "nextActiveCount must be non-negative: $nextActiveCount"
        }
        require(addedCount >= 0) {
            "addedCount must be non-negative: $addedCount"
        }
        require(removedCount >= 0) {
            "removedCount must be non-negative: $removedCount"
        }

        val changedCount = addedCount + removedCount
        if (previousActiveCount == 0) {
            if (removedCount > 0) {
                return PricingDownrankBadRunGuardEvaluation.Tripped(
                    reason = Reason.EXCEEDED_MAX_CHANGE_PERCENT,
                    previousActiveCount = previousActiveCount,
                    nextActiveCount = nextActiveCount,
                    addedCount = addedCount,
                    removedCount = removedCount,
                    changedCount = changedCount,
                    changePercent = null,
                )
            }
            if (nextActiveCount.toLong() > config.maxInitialActiveProducts) {
                return PricingDownrankBadRunGuardEvaluation.Tripped(
                    reason = Reason.EXCEEDED_MAX_INITIAL_ACTIVE_PRODUCTS,
                    previousActiveCount = previousActiveCount,
                    nextActiveCount = nextActiveCount,
                    addedCount = addedCount,
                    removedCount = removedCount,
                    changedCount = changedCount,
                    changePercent = null,
                )
            }
            return PricingDownrankBadRunGuardEvaluation.Allowed
        }

        val exceededCount = changedCount.toLong() > config.maxChangedProducts
        val percentGuardApplies = previousActiveCount.toLong() >= config.minBaselineForPercentGuard
        val exceededPercent = percentGuardApplies &&
            changedCount.toLong() * 100L > config.maxChangePercent * previousActiveCount.toLong()
        val changePercent = (changedCount.toDouble() / previousActiveCount.toDouble()) * 100.0

        val reason = when {
            exceededCount && exceededPercent -> Reason.EXCEEDED_BOTH
            exceededCount -> Reason.EXCEEDED_MAX_CHANGED_PRODUCTS
            exceededPercent -> Reason.EXCEEDED_MAX_CHANGE_PERCENT
            else -> null
        }

        return if (reason == null) {
            PricingDownrankBadRunGuardEvaluation.Allowed
        } else {
            PricingDownrankBadRunGuardEvaluation.Tripped(
                reason = reason,
                previousActiveCount = previousActiveCount,
                nextActiveCount = nextActiveCount,
                addedCount = addedCount,
                removedCount = removedCount,
                changedCount = changedCount,
                changePercent = changePercent,
            )
        }
    }
}
