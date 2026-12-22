package com.faire.homepage.critical_restocks

import org.joda.time.DateTime

internal data class CriticalRestocksLastPurchase(
    val lastOrderedAt: DateTime,
    val lastPendingAt: DateTime?,
) {
    fun reorderedAfter(cutoff: DateTime): Boolean =
        lastOrderedAt.isAfter(cutoff) || lastPendingAt?.isAfter(cutoff) == true
}
