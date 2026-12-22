package com.faire.catalogs.pricing_parity.mispricing.outreach.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.email.service.findBrandTokensSentSince
import com.faire.catalogs.pricing_parity.mispricing.outreach.task.MispricingOutreachEligibilityTask
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Months

private const val OUTREACH_CAP_MONTHS = 6

/**
 * Loads eligible brand rows for [MispricingOutreachEligibilityTask]: brands with at least one pending **overpriced**
 * universe price row in the lookback window, no overpriced REVIEW_REQUIRED rows in that window, egregious pricing
 * enforcement disabled, and no overpriced-outreach send within the prior six months.
 * Underpriced-only brands are handled by [UnderpricedMispricingOutreachEligibilityQuery] instead.
 */
internal interface MispricingOutreachEligibilityQuery {
    fun loadRows(): List<MispricingOutreachBrandRow>
}

internal data class MispricingOutreachBrandRow(
    val brandToken: Token<BRAND>,
    val pendingIssueCount: Long,
)

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class RealMispricingOutreachEligibilityQuery @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val msrpEmailSendTrackingService: MsrpEmailSendTrackingService,
) : MispricingOutreachEligibilityQuery {

    override fun loadRows(): List<MispricingOutreachBrandRow> {
        val now = clock.currentDateTime()
        val capturedAtCutoff = now.minusDays(settings.get(PENDING_PRICE_LOOKBACK_DAYS).toInt())
        val sinceExclusive = now.minus(Months.months(OUTREACH_CAP_MONTHS))

        val (enabledBrandTokens, countsByBrand) = transactor.callReplicaReadOnly { session ->
            val candidateBrandTokens = ProductUniverseProductOptionPriceQueries.findBrandTokensWithPendingPricesSince(
                session = session,
                capturedAtCutoff = capturedAtCutoff,
                issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            )

            val enforcementEnabledByBrandToken = settings.batchRead(
                candidateBrandTokens,
                BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525,
            )
            val enabledBrandTokens = candidateBrandTokens.filter {
                enforcementEnabledByBrandToken[it] != true
            }

            if (enabledBrandTokens.isEmpty()) {
                return@callReplicaReadOnly enabledBrandTokens to mapOf()
            }

            val countsByBrand = ProductUniverseProductOptionPriceQueries.countByBrandTokensAndStatusesGrouped(
                session = session,
                brandTokens = enabledBrandTokens,
                capturedAtCutoff = capturedAtCutoff,
                statuses = listOf(
                    ProductUniverseProductOptionPriceStatus.PENDING,
                    ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
                ),
                issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            )
            enabledBrandTokens to countsByBrand
        }

        if (enabledBrandTokens.isEmpty()) {
            return listOf()
        }

        val skippedByCap = msrpEmailSendTrackingService.findBrandTokensSentSince(
            brandTokens = enabledBrandTokens.toSet(),
            emailType = MsrpEmailType.MISPRICING_OUTREACH_OVERPRICED,
            sinceExclusive = sinceExclusive,
            endExclusive = now.plusSeconds(1),
        )

        return enabledBrandTokens.mapNotNull { brandToken ->
            val statusCounts = countsByBrand[brandToken].orEmpty()
            val pendingCount = statusCounts[ProductUniverseProductOptionPriceStatus.PENDING] ?: 0L
            val reviewRequiredCount = statusCounts[ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED] ?: 0L
            if (pendingCount == 0L || reviewRequiredCount > 0L || brandToken in skippedByCap) {
                null
            } else {
                MispricingOutreachBrandRow(brandToken = brandToken, pendingIssueCount = pendingCount)
            }
        }
    }
}
