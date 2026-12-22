package com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities

import org.joda.time.DateTime

data class MsrpEnforcementIssueScope(
    val capturedAtCutoff: DateTime,
    val openCycleWindowStart: DateTime?,
) {
    fun includes(capturedAt: DateTime, readyForActionsAt: DateTime?): Boolean =
        !capturedAt.isBefore(capturedAtCutoff) || isStampedInOpenCycle(readyForActionsAt)

    private fun isStampedInOpenCycle(readyForActionsAt: DateTime?): Boolean {
        val windowStart = openCycleWindowStart ?: return false
        return readyForActionsAt != null && !readyForActionsAt.isBefore(windowStart)
    }
}
