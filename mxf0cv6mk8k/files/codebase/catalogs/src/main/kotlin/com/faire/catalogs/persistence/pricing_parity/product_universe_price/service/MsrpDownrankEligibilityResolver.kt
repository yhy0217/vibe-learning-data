package com.faire.catalogs.persistence.pricing_parity.product_universe_price.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime

/**
 * Defines the contract for whether one egregious mispricing issue row makes its product
 * intentionally downranked after its enforcement deadline. Shared by the brand-portal
 * display path, daily-selection (B), comms (E), and tracking paths so they can't drift on what
 * "downrank-eligible" means.
 *
 * This object does **not** enforce ranking. Enforcement is the daily Airflow DAG
 * `pricing_downrank_products`, whose Snowflake SQL (`rebuild_pricing_downrank_products.sql`)
 * writes the Dynamo table `shared.pricing_downrank_products`. A Kotlin-only change here only moves
 * what the portal displays; shipping it without the matching SQL change tells brands they are
 * protected while the DAG keeps downranking them.
 *
 * A row is downrank-eligible iff it is egregious, past its deadline, in a candidate status
 * ([DOWNRANK_CANDIDATE_STATUSES]), and **not** shielded by the brand's open appeal:
 * shield when the brand has an open appeal whose `created_at` is at or before that row's deadline.
 * That covers both appeal-state rows and mid-appeal `PENDING` detections (no per-issue appeal link
 * required).
 *
 * Timing rule: an open appeal submitted **before** the deadline never newly downranks while it
 * stays open, even if review crosses the unchanged deadline — only the "remains downranked" case
 * applies (appeal submitted after the deadline was already downranked as `PENDING` at the
 * deadline). Once the appeal is decided and the row returns to overdue `PENDING` with no open
 * brand appeal, it is eligible again. The distinguishing signal is the brand's open-appeal
 * submission time (`msrp_violation_appeals.created_at`) versus the row's deadline.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
object MsrpDownrankEligibilityResolver {

    /**
     * Non-terminal issue statuses that can be downrank-eligible once past the deadline. All of
     * these are gated on the brand-wide open-appeal shield (appeal submitted after the deadline,
     * or no open appeal). Excludes [ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED]
     * (not yet a brand-facing issue) and the terminal statuses.
     */
    val DOWNRANK_CANDIDATE_STATUSES: Set<ProductUniverseProductOptionPriceStatus> =
        setOf(ProductUniverseProductOptionPriceStatus.PENDING) +
            ProductUniverseProductOptionPriceStatus.APPEAL_STATUSES

    /**
     * Whether the row described by these fields is intentionally downranked as of [now].
     *
     * @param deadline the row's enforcement deadline, or null when the row was never stamped.
     * @param appealSubmittedAt the submission time of the brand's open appeal
     *   (`MIN(msrp_violation_appeals.created_at)` where `decision` is null), or null when the brand
     *   has no open appeal. Consulted for every [DOWNRANK_CANDIDATE_STATUSES] row — including
     *   `PENDING` — so mid-appeal detections are shielded without a per-issue appeal link.
     */
    fun isDownrankEligible(
        isEgregious: Boolean?,
        status: ProductUniverseProductOptionPriceStatus,
        deadline: DateTime?,
        appealSubmittedAt: DateTime?,
        now: DateTime,
    ): Boolean {
        if (isEgregious != true) return false
        if (deadline == null || deadline.isAfter(now)) return false
        return when (status) {
            ProductUniverseProductOptionPriceStatus.PENDING,
            ProductUniverseProductOptionPriceStatus.APPEALED,
            -> appealSubmittedAt == null || appealSubmittedAt.isAfter(deadline)
            ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            ProductUniverseProductOptionPriceStatus.REJECTED,
            ProductUniverseProductOptionPriceStatus.INVALID,
            ProductUniverseProductOptionPriceStatus.RESOLVED,
            ProductUniverseProductOptionPriceStatus.STALE,
            -> false
        }
    }
}
