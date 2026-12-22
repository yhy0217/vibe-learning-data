package com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities

import org.joda.time.DateTime

data class BrandPricingIssueCycleMetadata(
    val lastScannedAt: DateTime? = null,
    val audit: Map<String, String> = mapOf(),
    val msrpViolationBatchRunsByDagId: Map<String, MsrpViolationBatchRun> = mapOf(),
    val cooldownBlockExpiresAt: DateTime? = null,
) {
    fun capturedAtOnOrAfter(
        openFirstCaptureAt: DateTime?,
        lastClosedWindowEnd: DateTime?,
    ): DateTime? {
        if (openFirstCaptureAt != null) {
            return listOfNotNull(openFirstCaptureAt, lastScannedAt).minOrNull()
        }
        return lastScannedAt ?: lastClosedWindowEnd
    }
}

data class MsrpViolationBatchRun(
    val runId: String,
    val runAt: DateTime,
    val ingestedAt: DateTime,
    val issueCount: Int,
    val createdCount: Int,
)
