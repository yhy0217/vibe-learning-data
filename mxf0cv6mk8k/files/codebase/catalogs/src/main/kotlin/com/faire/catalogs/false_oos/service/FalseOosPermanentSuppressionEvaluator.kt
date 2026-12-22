package com.faire.catalogs.false_oos.service

import org.joda.time.DateTime

/**
 * Shared by [FalseOosExclusionService.isPermanentlySuppressed] and
 * [RealFalseOosDetectionDataLoader]'s exclusion filter: once `firstExcludedAt + 1y <= now`, a brand
 * is treated as permanently suppressed for the product option, independent of the resurfacing
 * cadence on `lastExcludedAt` and of whether the CRDB TTL job has already reaped the row.
 */
internal object FalseOosPermanentSuppressionEvaluator {
    private const val SUPPRESSION_WINDOW_YEARS = 1

    fun isPermanentlySuppressed(firstExcludedAt: DateTime, now: DateTime): Boolean {
        return !firstExcludedAt.plusYears(SUPPRESSION_WINDOW_YEARS).isAfter(now)
    }
}
