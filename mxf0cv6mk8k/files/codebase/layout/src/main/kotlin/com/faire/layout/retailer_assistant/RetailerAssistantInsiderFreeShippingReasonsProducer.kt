package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.retailers.free_shipping.DetailedFreeShippingReason
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val INSIDER_FREE_SHIPPING_REASONS_TIMEOUT: Duration = Duration.ofMillis(300)

/**
 * Fetches each brand's Insider free-shipping reason, or null when there are no brands or the retailer can have no
 * extended Insider benefits.
 * It runs alongside the Insider node instead of after it, since it does not read the applicable benefits; the
 * free-shipping offers node joins the two. A timeout or failure here leaves the free-shipping offers unset.
 */
@Singleton
internal class RetailerAssistantInsiderFreeShippingReasonsProducer @Inject constructor(
    private val coreInsiderBenefitService: CoreInsiderBenefitService,
) : Producer {
    override val timeout: Duration = INSIDER_FREE_SHIPPING_REASONS_TIMEOUT

    @Produces
    fun produces(
        retailer: InsiderBenefitServiceRetailer?,
        brandsByToken: Map<Token<BRAND>, InsiderBenefitsFetcherBrand>,
    ): Map<Token<BRAND>, DetailedFreeShippingReason>? {
        if (retailer == null || brandsByToken.isEmpty()) return null

        return coreInsiderBenefitService.getExtendedDetailedFreeShippingReasons(
            retailer = retailer,
            brandTokens = brandsByToken.keys,
            considerEligibleAsActive = false,
        )
    }
}
