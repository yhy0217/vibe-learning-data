package com.faire.carts.retailer_engagement_signals

import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.BRAND_SEARCH
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.BRAND_VIEW
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.PRODUCT_VIEW
import org.joda.time.DateTime

private const val SEND_DELAY_HOURS = 7
private const val QUIET_WINDOW_HOURS = 1
private const val ACTIVITY_LOOKBACK_HOURS = 8

internal object RetailerEngagementSignalRanker {
    const val SCAN_LOOKBACK_HOURS = SEND_DELAY_HOURS + QUIET_WINDOW_HOURS

    private val ACTION_TYPE_PRIORITY = listOf(PRODUCT_VIEW, BRAND_VIEW, BRAND_SEARCH)

    private val RANKING = compareBy<RetailerEngagementSignalCandidate> { ACTION_TYPE_PRIORITY.indexOf(it.actionType) }
        .thenByDescending { it.lastOccurredAt }
        .thenByDescending { it.interactionCount }
        .thenBy { it.entityToken }

    fun isDue(newestOccurredAt: DateTime, now: DateTime): Boolean {
        val sendWindowEnd = now.minusHours(SEND_DELAY_HOURS)
        val sendWindowStart = sendWindowEnd.minusHours(QUIET_WINDOW_HOURS)
        return newestOccurredAt >= sendWindowStart && newestOccurredAt < sendWindowEnd
    }

    fun rank(
        candidates: List<RetailerEngagementSignalCandidate>,
        now: DateTime,
    ): List<RetailerEngagementSignalCandidate> {
        val newest = candidates.maxOfOrNull { it.lastOccurredAt } ?: return listOf()
        if (newest >= now.minusHours(SEND_DELAY_HOURS)) return listOf()

        val activityStart = newest.minusHours(ACTIVITY_LOOKBACK_HOURS)
        return candidates
            .filter { it.lastOccurredAt >= activityStart }
            .sortedWith(RANKING)
    }
}
