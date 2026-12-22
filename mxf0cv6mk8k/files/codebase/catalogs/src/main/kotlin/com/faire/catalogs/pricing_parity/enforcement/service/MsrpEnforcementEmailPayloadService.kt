package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Builds [MsrpEnforcementBrandEmailData] payloads from pending mispricing issues. */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementEmailPayloadService @Inject constructor(
    private val transactor: Transactor,
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
) {
    fun loadEmailData(brandToken: Token<BRAND>): MsrpEnforcementBrandEmailData? {
        return transactor.callPrimaryReadOnly { session ->
            buildEmailData(session, brandToken)
        }
    }

    private fun buildEmailData(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): MsrpEnforcementBrandEmailData? {
        val issueScope = deadlineResolver.issueScopeFor(session, brandToken)
        val hasStampedPendingIssue = ProductUniverseProductOptionPriceQueries.existsStampedPendingByBrandToken(
            session = session,
            brandToken = brandToken,
            issueScope = issueScope,
        )
        if (!hasStampedPendingIssue) return null

        val resolutionDueAt = deadlineResolver.deadlineFor(session, brandToken)?.deadlineAt?.millis ?: return null
        val egregiousPendingIssuesCount = ProductUniverseProductOptionPriceQueries.countEgregiousPendingProductsByBrandToken(
            session = session,
            brandToken = brandToken,
            issueScope = issueScope,
        )
        val nonEgregiousPendingIssuesCount = ProductUniverseProductOptionPriceQueries.countNonEgregiousPendingProductsByBrandToken(
            session = session,
            brandToken = brandToken,
            capturedAtCutoff = issueScope.capturedAtCutoff,
        )

        val sources = ProductUniverseProductOptionPriceQueries.findDistinctPendingSourcesByBrandToken(
            session = session,
            brandToken = brandToken,
            issueScope = issueScope,
        )
        val source = sources.singleOrNull() ?: BRAND_WEBSITE

        val reopenedIssuesCount = ProductUniverseProductOptionPriceQueries.countEgregiousPendingReopenedProductsByBrandToken(
            session = session,
            brandToken = brandToken,
            issueScope = issueScope,
        )

        return MsrpEnforcementBrandEmailData(
            brandToken = brandToken,
            egregiousPendingIssuesCount = egregiousPendingIssuesCount,
            nonEgregiousPendingIssuesCount = nonEgregiousPendingIssuesCount,
            resolutionDueAt = resolutionDueAt,
            source = source,
            reopenedIssuesCount = reopenedIssuesCount,
        )
    }
}
