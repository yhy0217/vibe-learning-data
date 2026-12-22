package com.faire.catalogs.persistence.pricing_parity.product_universe_price.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * Brand-facing ordering for the mispricing issues returned by the price-issues endpoint.
 *
 * Issues are bucketed first by [ProductUniverseProductOptionPriceStatus], and within each status
 * bucket egregious issues sort before non-egregious ones. The status buckets are ordered:
 * PENDING, APPEALED, RESOLVED, REJECTED. Any other status
 * (e.g. REVIEW_REQUIRED / INVALID, which are never returned to the brand) sorts last.
 *
 * The same priority is consumed in two places that must stay in sync:
 *  - [priority] backs the in-memory [rowComparator] used to order option-issues within a product.
 *  - [SQL_PRIORITY_CASE] backs the DB-side product pagination `ORDER BY` (via `MIN(...)` per product).
 *
 * Both are derived from [STATUS_BUCKET_ORDER] so adding/reordering a bucket updates them together.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object MispricingIssueSortOrder {
    private val STATUS_BUCKET_ORDER = listOf(
        ProductUniverseProductOptionPriceStatus.PENDING,
        ProductUniverseProductOptionPriceStatus.APPEALED,
        ProductUniverseProductOptionPriceStatus.RESOLVED,
        ProductUniverseProductOptionPriceStatus.REJECTED,
    )

    /** Priority assigned to statuses outside [STATUS_BUCKET_ORDER]; sorts after every known bucket. */
    private val FALLBACK_PRIORITY = STATUS_BUCKET_ORDER.size * 2

    /**
     * Lower value sorts first. Within a status bucket an egregious row precedes a non-egregious one,
     * so each known status spans two adjacent values (egregious = even, non-egregious = odd).
     */
    fun priority(status: ProductUniverseProductOptionPriceStatus, isEgregious: Boolean?): Int {
        val bucketIndex = STATUS_BUCKET_ORDER.indexOf(status)
        if (bucketIndex < 0) return FALLBACK_PRIORITY
        return bucketIndex * 2 + if (isEgregious == true) 0 else 1
    }

    /**
     * SQL `CASE` expression mirroring [priority] over the `status` and `is_egregious` columns.
     * `is_egregious = true` is null-safe (NULL falls through to the non-egregious branch), matching
     * `isEgregious == true` in [priority]. Enum names are compile-time constants, so this is
     * injection-safe to interpolate into a native query.
     */
    val SQL_PRIORITY_CASE: String = buildString {
        append("CASE")
        for ((index, status) in STATUS_BUCKET_ORDER.withIndex()) {
            append(" WHEN status = '${status.name}' AND is_egregious = true THEN ${index * 2}")
            append(" WHEN status = '${status.name}' THEN ${index * 2 + 1}")
        }
        append(" ELSE $FALLBACK_PRIORITY END")
    }

    /**
     * Orders option-issue rows by status bucket, then egregious-first within the bucket, then by
     * descending ranking score, with stable token tiebreakers. NULL ranking scores sort last.
     */
    val rowComparator: Comparator<DbCatalogProductUniverseProductOptionPrice> =
        compareBy<DbCatalogProductUniverseProductOptionPrice> { priority(it.status, it.isEgregious) }
            .thenByDescending { it.rankingScore ?: Double.NEGATIVE_INFINITY }
            .thenBy { it.productToken }
            .thenBy { it.token }
}
