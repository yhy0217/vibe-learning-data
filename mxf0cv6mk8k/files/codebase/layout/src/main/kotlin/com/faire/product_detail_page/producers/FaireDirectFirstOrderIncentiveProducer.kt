package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.bpsToPercentage
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.direct.FaireDirectFirstOrderIncentiveService
import com.faire.layout.product_page.PdpInfoHierarchyRedesignGate
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.FaireDirectIncentiveBadgeLabel
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces the localized Faire Direct first-order incentive label for the PDP header-tag badge, or null when the
 * retailer has no Faire Direct sign-up (ELEVATE_SIGNUP) percentage discount for this brand.
 *
 * The monolith producer reaches this through `BrandDiscountsAggregator.getValidElevateDiscounts`, which takes the
 * monolith `DbRetailer` entity and whose implementation keys off that entity's internal database id — neither of
 * which exists in Layout. [FaireDirectFirstOrderIncentiveService] is the token-based replacement for that read,
 * already serving Layout's own `elevate_signup_discounts` / `retailers` / `brand_discounts` replicas (EVA-358).
 *
 * The monolith reads `amountBps ?: originalAmountBps`, each guarded by `takeIf { it > 0 }`. That is deliberately
 * *not* repeated here: [com.faire.direct.FaireDirectFirstOrderIncentiveResolver] documents that under this caller
 * shape the displayed percentage is always the row's `amountBps`, so it collapses the two fields into one non-null
 * value and already returns null when it is not positive. Re-checking would be dead code.
 *
 * Gated on the redesign setting so the discount read is skipped for control traffic that would discard the result.
 */
@Singleton
internal class FaireDirectFirstOrderIncentiveProducer @Inject constructor(
    private val faireDirectFirstOrderIncentiveService: FaireDirectFirstOrderIncentiveService,
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val settings: Settings,
) : Producer {
    @Produces
    @FaireDirectIncentiveBadgeLabel
    fun produce(
        brandToken: Token<BRAND>,
        sessionData: SessionData,
    ): String? {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null
        if (!PdpInfoHierarchyRedesignGate.isAboveTheFoldEnabled(settings, retailerSessionData)) return null

        val incentive = faireDirectFirstOrderIncentiveService.getFirstOrderIncentive(
            retailerToken = retailerSessionData.retailerToken,
            brandToken = brandToken,
        ) ?: return null

        val formattedPercentage = incentive.amountBps.bpsToPercentage().toInt().toString()

        // Mirror the monolith: the "(up to {max})" copy when the cap is present, the no-cap copy otherwise.
        val maxAmount = incentive.maxPercentageDiscountAmount
        return if (maxAmount != null) {
            stringTranslator.get(
                "pdp.header_tag.faire_direct_incentive",
                formattedPercentage,
                moneyFormatter.format(maxAmount, showCents = MoneyFormatter.ShowCents.NEVER),
            )
        } else {
            stringTranslator.get(
                "pdp.header_tag.faire_direct_incentive_no_cap",
                formattedPercentage,
            )
        }
    }
}
