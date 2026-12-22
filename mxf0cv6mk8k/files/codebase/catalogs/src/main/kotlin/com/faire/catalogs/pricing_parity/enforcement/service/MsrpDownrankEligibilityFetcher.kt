package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries.DownrankCandidateRow
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.MsrpDownrankEligibilityResolver.isDownrankEligible
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Composes the shared post-deadline downrank-eligibility contract ([isDownrankEligible]) with the
 * reads needed to apply it: candidate rows from [ProductUniverseProductOptionPriceQueries], each
 * row's deadline from [MsrpEnforcementDeadlineResolver], plus the brand-level open-appeal submission
 * time ([MsrpViolationAppealQueries.findOpenAppealSubmittedAtByBrandTokens]) that shields every
 * candidate row for a brand — including mid-appeal `PENDING` detections — when the open appeal
 * predates that row's deadline.
 *
 * Reused by the comms (E) selection/payload/re-check paths and any tracking. This mirrors the
 * contract only; the Airflow DAG `pricing_downrank_products` /
 * `rebuild_pricing_downrank_products.sql` is what writes `shared.pricing_downrank_products`.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpDownrankEligibilityFetcher @Inject constructor(
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
) {

    /** Brands with at least one intentionally-downranked (post-deadline) product as of [now]. */
    fun findBrandTokensWithDownrankEligibleProducts(
        session: ReadSession,
        now: DateTime,
    ): Set<Token<BRAND>> =
        findDownrankEligibleRows(
            session = session,
            now = now,
            brandTokens = null,
        ).mapToSet { it.brandToken }

    /**
     * Products that are intentionally downranked (post-deadline) as of [now], paired with their brand.
     * Optionally restricted to [brandTokens]; `null` scans all brands and an empty set matches nothing.
     */
    fun findDownrankEligibleProducts(
        session: ReadSession,
        now: DateTime,
        brandTokens: Set<Token<BRAND>>? = null,
    ): Set<DownrankEligibleProduct> {
        return findDownrankEligibleRows(
            session = session,
            now = now,
            brandTokens = brandTokens,
        ).mapToSet { row ->
            DownrankEligibleProduct(
                productToken = row.productToken,
                brandToken = row.brandToken,
            )
        }
    }

    /** Products of [brandToken] that are intentionally downranked (post-deadline) as of [now]. */
    fun findDownrankEligibleProductTokensByBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        now: DateTime,
    ): Set<Token<PRODUCT>> =
        findDownrankEligibleRowsByBrand(
            session = session,
            brandToken = brandToken,
            now = now,
        ).mapToSet { it.productToken }

    /** Option price rows of [brandToken] that make their product downranked (post-deadline) as of [now]. */
    fun findDownrankEligibleRowsByBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        now: DateTime,
    ): List<DownrankCandidateRow> =
        findDownrankEligibleRows(
            session = session,
            now = now,
            brandTokens = setOf(brandToken),
        )

    private fun findDownrankEligibleRows(
        session: ReadSession,
        now: DateTime,
        brandTokens: Collection<Token<BRAND>>?,
    ): List<DownrankCandidateRow> {
        val candidates = ProductUniverseProductOptionPriceQueries.findDownrankCandidateRows(
            session = session,
            readyForActionsPastDeadlineCutoff = deadlineResolver.readyForActionsPastDeadlineCutoff(now),
            brandTokens = brandTokens,
        )
        if (candidates.isEmpty()) return listOf()

        val candidateBrandTokens = candidates.mapToSet { it.brandToken }
        val issueDeadlinesByBrandToken = deadlineResolver.issueDeadlinesByBrandToken(
            session = session,
            brandTokens = candidateBrandTokens,
        )
        val openAppealSubmittedAtByBrandToken =
            MsrpViolationAppealQueries.findOpenAppealSubmittedAtByBrandTokens(
                session = session,
                brandTokens = candidateBrandTokens,
            )

        return candidates.filter { row ->
            isDownrankEligible(
                isEgregious = true,
                status = row.status,
                deadline = issueDeadlinesByBrandToken.getValue(row.brandToken).deadlineOf(row.readyForActionsAt),
                appealSubmittedAt = openAppealSubmittedAtByBrandToken[row.brandToken],
                now = now,
            )
        }
    }

    data class DownrankEligibleProduct(
        val productToken: Token<PRODUCT>,
        val brandToken: Token<BRAND>,
    )
}
