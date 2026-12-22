package com.faire.catalogs.false_oos.service

import com.faire.catalogs.false_oos.persistence.cache.FalseOosBannerCache
import com.faire.catalogs.false_oos.persistence.entities.DbFalseOosProductOptionExclusion
import com.faire.catalogs.false_oos.persistence.entities.FalseOosExclusionReason
import com.faire.catalogs.false_oos.persistence.queries.BrandProductOptionExclusionKey
import com.faire.catalogs.false_oos.persistence.queries.FalseOosProductOptionExclusionQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRODUCT_PURCHASABILITY)

/**
 * Application-level service for false-OOS product-option exclusions.
 *
 * Responsibilities:
 *  - Upsert exclusions with a tiered cadence on `last_excluded_at`:
 *     - history length < 3  →  `last_excluded_at = NOW() + 30d`
 *     - history length ≥ 3  →  `last_excluded_at = NOW() + 90d`
 *  - Append (never replace) `exclusionHistory` on every upsert.
 *  - Carry forward `reason` and `reason_text` from the latest exclusion event.
 *  - Delete exclusion rows for `(brandToken, productOptionToken)` pairs.
 *  - Invalidate the brand-level [FalseOosBannerCache] entry on any write so the banner reflects the
 *    new state on the next read, and the [FalseOosDetectionService.invalidate] result cache so the
 *    just-dismissed option stops driving the banner before the detection cache TTL elapses.
 *    Without the detection-cache invalidation the exclusion filter inside
 *    `RealFalseOosDetectionDataLoader` would be bypassed by the cached `FalseOosDetectionResult`.
 *  - Enforce a 1-year proactive suppression window on top of the CRDB TTL: once
 *    `firstExcludedAt + 1y <= NOW()`, the brand is treated as permanently suppressed for that
 *    product option.
 *
 * Reads go through [FalseOosProductOptionExclusionQueries]; writes call `session.save`/`update`/
 * `delete` directly so the transactor scope and cache invalidation stay co-located with the
 * tiered-cadence business logic.
 */
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@Singleton
class FalseOosExclusionService @Inject internal constructor(
    private val transactor: Transactor,
    private val bannerCache: FalseOosBannerCache,
    private val detectionService: FalseOosDetectionService,
    private val clock: Clock,
) {
    /**
     * Upsert an exclusion for the given `(brandToken, productOptionToken)` pair.
     *
     *  - On first call (no prior history): creates the row with `firstExcludedAt = NOW()`,
     *    `lastExcludedAt = NOW() + 30d`, `exclusionHistory` containing exactly one entry.
     *  - On the 2nd call: appends to history, keeps `lastExcludedAt = NOW() + 30d` (length still < 3).
     *  - On the 3rd or any later call: appends to history, sets `lastExcludedAt = NOW() + 90d`.
     *
     * Invalidates the banner cache for [brandToken] on completion.
     */
    fun upsertExclusion(
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION>,
        reason: FalseOosExclusionReason,
        reasonText: String?,
    ) {
        transactor.callPrimary { session ->
            doUpsertExclusion(
                session = session,
                brandToken = brandToken,
                productOptionToken = productOptionToken,
                reason = reason,
                reasonText = reasonText,
            )
        }
        invalidateCachesQuietly(brandToken)
    }

    /**
     * Batch entry describing one (brand, product option) exclusion to upsert. See [upsertExclusions].
     */
    data class ExclusionEntry(
        val brandToken: Token<BRAND>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val reason: FalseOosExclusionReason,
        val reasonText: String?,
    )

    /**
     * Batch variant of [upsertExclusion] driven by `FalseOosExclusionsAction`. All entries are
     * upserted inside a single transaction (atomic commit or full rollback — so no partial-failure
     * stale-cache problem). On commit, the detection and banner caches are invalidated once per
     * distinct brand. Mirrors [deleteExclusions]'s single-transaction-plus-batched-invalidate
     * pattern.
     *
     * Returns the number of entries upserted.
     */
    fun upsertExclusions(entries: Collection<ExclusionEntry>): Int {
        if (entries.isEmpty()) return 0
        transactor.callPrimary { session ->
            for (entry in entries) {
                doUpsertExclusion(
                    session = session,
                    brandToken = entry.brandToken,
                    productOptionToken = entry.productOptionToken,
                    reason = entry.reason,
                    reasonText = entry.reasonText,
                )
            }
        }
        invalidateCachesQuietlyForBrands(entries.mapToSet { it.brandToken })
        return entries.size
    }

    /** DB-only upsert shared by [upsertExclusion] and [upsertExclusions]; does not invalidate caches. */
    private fun doUpsertExclusion(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION>,
        reason: FalseOosExclusionReason,
        reasonText: String?,
    ) {
        val now = clock.currentDateTime()
        val existing = FalseOosProductOptionExclusionQueries.singleOrNull(
            session = session,
            brandToken = brandToken,
            productOptionToken = productOptionToken,
        )
        val newHistorySize = (existing?.exclusionHistory?.entries?.size ?: 0) + 1
        val nextLastExcludedAt = computeNextLastExcludedAt(now, newHistorySize)
        if (existing != null) {
            existing.appendExclusion(
                now = now,
                reason = reason,
                reasonText = reasonText,
                nextLastExcludedAt = nextLastExcludedAt,
            )
            session.update(existing)
        } else {
            session.save(
                DbFalseOosProductOptionExclusion.create(
                    brandToken = brandToken,
                    productOptionToken = productOptionToken,
                    now = now,
                    reason = reason,
                    reasonText = reasonText,
                    lastExcludedAt = nextLastExcludedAt,
                ),
            )
        }
    }

    /**
     * Delete exclusion rows for the given `(brandToken, productOptionToken)` pairs. Invalidates the
     * banner cache for every distinct brand involved. Returns the number of rows actually deleted.
     */
    fun deleteExclusions(
        keys: Collection<BrandProductOptionExclusionKey>,
    ): Int {
        if (keys.isEmpty()) return 0
        val deleted = transactor.callPrimary { session ->
            val rows = FalseOosProductOptionExclusionQueries.findByKeys(session, keys)
            for (row in rows) { session.delete(row) }
            rows.size
        }
        invalidateCachesQuietlyForBrands(keys.mapToSet { it.brandToken })
        return deleted
    }

    /**
     * Returns true if the brand is permanently suppressed for the given product option, i.e.
     * `firstExcludedAt + 1y <= NOW()`.
     *
     * Returns false if there is no exclusion row yet, or the suppression window has not yet elapsed.
     * Suppression is enforced proactively at read time, independent of whether the CRDB TTL job has
     * already reaped the row.
     */
    fun isPermanentlySuppressed(
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): Boolean {
        val now = clock.currentDateTime()
        val firstExcludedAt: DateTime? = transactor.callReplicaReadOnly { session ->
            FalseOosProductOptionExclusionQueries.firstExcludedAt(
                session = session,
                brandToken = brandToken,
                productOptionToken = productOptionToken,
            )
        }
        if (firstExcludedAt == null) return false
        return FalseOosPermanentSuppressionEvaluator.isPermanentlySuppressed(firstExcludedAt, now)
    }

    private fun computeNextLastExcludedAt(now: DateTime, historySize: Int): DateTime {
        return if (historySize < TIERED_CADENCE_THRESHOLD) {
            now.plusDays(SHORT_CADENCE_DAYS)
        } else {
            now.plusDays(LONG_CADENCE_DAYS)
        }
    }

    /**
     * Invalidate both caches for [brandToken], swallowing-and-logging cache errors so a Redis
     * blip on one call can't prevent the other from running. Detection cache is invalidated
     * first because the banner cache loads from it — a concurrent reader missing the banner
     * cache between the two calls would otherwise re-populate it from a still-warm detection
     * cache and pin stale data.
     */
    private fun invalidateCachesQuietly(brandToken: Token<BRAND>) {
        runCatching { detectionService.invalidate(brandToken) }
            .onFailure { logger.warn(it, "Failed to invalidate detection cache", mapOf("brandToken" to brandToken)) }
        runCatching { bannerCache.invalidate(brandToken) }
            .onFailure { logger.warn(it, "Failed to invalidate banner cache", mapOf("brandToken" to brandToken)) }
    }

    /**
     * Batch variant of [invalidateCachesQuietly] used by [upsertExclusions] and [deleteExclusions].
     * Detection cache is invalidated per distinct brand first (banner cache loads from it — see
     * [invalidateCachesQuietly]), then the banner cache is invalidated in one batched call.
     */
    private fun invalidateCachesQuietlyForBrands(brandTokens: Set<Token<BRAND>>) {
        if (brandTokens.isEmpty()) return
        for (brandToken in brandTokens) {
            runCatching { detectionService.invalidate(brandToken) }
                .onFailure { logger.warn(it, "Failed to invalidate detection cache", mapOf("brandToken" to brandToken)) }
        }
        runCatching { bannerCache.invalidateAll(brandTokens) }
            .onFailure {
                logger.warn(
                    it,
                    "Failed to invalidate banner cache",
                    mapOf("brandTokenCount" to brandTokens.size, "brandTokens" to brandTokens),
                )
            }
    }

    companion object {
        /** Number of history entries (inclusive of the current one) at which the cadence flips. */
        internal const val TIERED_CADENCE_THRESHOLD: Int = 3
        internal const val SHORT_CADENCE_DAYS: Int = 30
        internal const val LONG_CADENCE_DAYS: Int = 90
    }
}
