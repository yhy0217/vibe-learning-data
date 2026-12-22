package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Applies status and review-status changes to a [DbCatalogProductUniverseProductOptionPrice] within a
 * caller-provided [WriteSession], delegating status enforcement to the entity's state machine. Callers
 * use the intent API on [MsrpMispricingIssueService], which owns the transaction boundary.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpMispricingIssueTransitioner @Inject constructor(
    private val clock: Clock,
    private val validator: MsrpMispricingIssueValidator,
) {
    fun transitionStatus(
        session: WriteSession,
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        newStatus: ProductUniverseProductOptionPriceStatus,
        reason: String,
    ) {
        transitionStatus(session, loadForUpdate(session, token), newStatus, reason)
    }

    /**
     * Transitions an [issue] the caller already loaded under lock, so batch callers can lock a whole
     * chunk in one query instead of one `SELECT ... FOR UPDATE` per row.
     */
    fun transitionStatus(
        session: WriteSession,
        issue: DbCatalogProductUniverseProductOptionPrice,
        newStatus: ProductUniverseProductOptionPriceStatus,
        reason: String,
    ) {
        issue.transitionStatus(session, newStatus, clock)
        logger.info(
            "msrp_issue_status_transition",
            mapOf(
                "priceToken" to issue.token.id,
                "newStatus" to newStatus.name,
                "reason" to reason,
            ),
        )
    }

    fun setReviewStatus(
        session: WriteSession,
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        reviewStatus: ProductUniverseProductOptionPriceReviewStatus,
    ) {
        val issue = loadForUpdate(session, token)
        validator.validateReviewStatusCoherence(issue.status, reviewStatus)
        issue.setReviewStatus(session, reviewStatus)
    }

    fun loadForUpdate(
        session: WriteSession,
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): DbCatalogProductUniverseProductOptionPrice {
        return ProductUniverseProductOptionPriceQueries.findByTokenOrNullForUpdate(session, token)
            ?: throw IllegalArgumentException("No mispricing issue found for token ${token.id}")
    }
}
