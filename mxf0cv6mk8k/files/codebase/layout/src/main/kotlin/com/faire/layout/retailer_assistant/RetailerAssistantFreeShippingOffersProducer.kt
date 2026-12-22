package com.faire.layout.retailer_assistant

import com.faire.brand.promos.FaireFundedPromo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.retailer_assistant.RetailerAssistantFreeShippingOffersResolver.RetailerContext
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Loader
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.LayoutBrandToBrandConverter.toBrandProto
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.RetailerAssistantBrand.ShippingAndBenefits.FreeShippingOffer
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.retailers.free_shipping.DetailedFreeShippingReason
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.insider.CoreInsiderBenefitService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val FREE_SHIPPING_OFFERS_TIMEOUT: Duration = Duration.ofMillis(300)

/**
 * Resolves each returned brand's free-shipping offers from lookups that run as their own time-bounded nodes, so they
 * run in parallel. Each upstream lookup is read as a [Result] so its unavailability is recorded under its own
 * [Loader] label and leaves the offers unset without attributing the failure to this node. It joins the Insider
 * node's benefits with the Insider free-shipping reasons, which are fetched in parallel. This node is time-bounded
 * too, because the page's batched Insider dedup check it runs can read Insider benefits remotely.
 */
@Singleton
internal class RetailerAssistantFreeShippingOffersProducer @Inject constructor(
    private val freeShippingOffersResolver: RetailerAssistantFreeShippingOffersResolver,
) : Producer {
    override val timeout: Duration = FREE_SHIPPING_OFFERS_TIMEOUT

    @Produces
    fun produces(
        retailerContext: Result<RetailerContext?>,
        returnedBrands: List<LayoutBrand>,
        promoCollectionsByBrand: Result<Map<Token<BRAND>, List<BrandPromoCollection>>>,
        faireFundedPromosByBrand: Result<Map<Token<BRAND>, FaireFundedPromo>>,
        guaranteedFreeShippingThresholdsByBrand: Result<Map<Token<BRAND>, FaireMoney?>>,
        applicableBenefitsByBrandToken: Result<Map<Token<BRAND>, ApplicableMembershipBenefits>>,
        insiderFreeShippingReasonsByBrandToken: Result<Map<Token<BRAND>, DetailedFreeShippingReason>?>,
    ): Map<Token<BRAND>, List<FreeShippingOffer>>? {
        if (returnedBrands.isEmpty()) return mapOf()

        val anyStageOneUnavailable = listOf(
            RetailerAssistantLoaderResults.recordIfUnavailable(
                result = retailerContext,
                loader = Loader.FREE_SHIPPING_RETAILER_CONTEXT,
            ),
            RetailerAssistantLoaderResults.recordIfUnavailable(
                result = promoCollectionsByBrand,
                loader = Loader.BRAND_PROMO_COLLECTIONS,
            ),
            RetailerAssistantLoaderResults.recordIfUnavailable(
                result = faireFundedPromosByBrand,
                loader = Loader.FAIRE_FUNDED_PROMOS,
            ),
            RetailerAssistantLoaderResults.recordIfUnavailable(
                result = guaranteedFreeShippingThresholdsByBrand,
                loader = Loader.GUARANTEED_FREE_SHIPPING_THRESHOLDS,
            ),
            RetailerAssistantLoaderResults.recordIfUnavailable(
                result = insiderFreeShippingReasonsByBrandToken,
                loader = Loader.INSIDER_FREE_SHIPPING_REASONS,
            ),
        ).any { it }

        if (anyStageOneUnavailable || applicableBenefitsByBrandToken.isFailure) {
            return null
        }

        val resolvedRetailerContext = retailerContext.getOrThrow() ?: return mapOf()

        return freeShippingOffersResolver.resolve(
            retailerContext = resolvedRetailerContext,
            brands = returnedBrands.map { it.toBrandProto(shipsFromAddress = null) },
            lookups = RetailerAssistantFreeShippingOffersResolver.Lookups(
                promoCollectionsByBrand = promoCollectionsByBrand.getOrThrow(),
                faireFundedPromosByBrand = faireFundedPromosByBrand.getOrThrow(),
                guaranteedFreeShippingThresholdsByBrand = guaranteedFreeShippingThresholdsByBrand.getOrThrow(),
                insiderBrandBenefitsByBrandToken = insiderBrandBenefits(
                    applicableBenefitsByBrandToken = applicableBenefitsByBrandToken.getOrThrow(),
                    insiderFreeShippingReasonsByBrandToken = insiderFreeShippingReasonsByBrandToken.getOrThrow(),
                ),
            ),
        )
    }

    /**
     * Joins the parallel Insider Stage-1 lookups using [CoreInsiderBenefitService.toInsiderBrandBenefits], matching
     * `getBenefitsByBrandExtended(..., considerEligibleAsActive = false)`. The applicable-benefits node's
     * `canHaveBenefits` gate (`active || eligible || EU co-funded`) strictly covers `canHaveExtendedBenefits`
     * (`active || eligible`), and both paths return empty when `insiderFreeShippingReasonsByBrandToken` is null.
     */
    private fun insiderBrandBenefits(
        applicableBenefitsByBrandToken: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        insiderFreeShippingReasonsByBrandToken: Map<Token<BRAND>, DetailedFreeShippingReason>?,
    ): Map<Token<BRAND>, InsiderBrandBenefits> {
        if (insiderFreeShippingReasonsByBrandToken == null) return mapOf()

        return CoreInsiderBenefitService.toInsiderBrandBenefits(
            applicableBenefits = applicableBenefitsByBrandToken,
            detailedFreeShippingReasons = insiderFreeShippingReasonsByBrandToken,
        )
    }
}
