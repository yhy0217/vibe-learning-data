package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.retailers.insider.InsiderBenefitsEligibilityResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val INSIDER_BENEFITS_TIMEOUT: Duration = Duration.ofMillis(300)

/**
 * Fetches the retailer's Insider benefits per brand once per request. The Insider field and the free-shipping offers
 * both read this result, so a timeout or failure here leaves both unset. Retailers who cannot have Insider benefits get
 * no benefits without a lookup; `canHaveBenefits` (`active || eligible || EU co-funded`) strictly covers
 * `RealCoreInsiderBenefitService.canHaveExtendedBenefits(..., considerEligibleAsActive = false)` (`active || eligible`),
 * so every retailer eligible for extended free-shipping reasons still fetches applicable benefits here.
 */
@Singleton
internal class RetailerAssistantInsiderBenefitsProducer @Inject constructor(
    private val coreInsiderBenefitService: CoreInsiderBenefitService,
    private val insiderBenefitsEligibilityResolver: InsiderBenefitsEligibilityResolver,
) : Producer {
    override val timeout: Duration = INSIDER_BENEFITS_TIMEOUT

    @Produces
    fun produces(
        retailer: InsiderBenefitServiceRetailer?,
        brandsByToken: Map<Token<BRAND>, InsiderBenefitsFetcherBrand>,
    ): Map<Token<BRAND>, ApplicableMembershipBenefits> {
        if (retailer == null || brandsByToken.isEmpty()) return mapOf()
        if (!insiderBenefitsEligibilityResolver.canHaveBenefits(retailer)) return mapOf()

        return coreInsiderBenefitService.getBenefitsByBrands(retailer = retailer, brands = brandsByToken.values)
    }
}
