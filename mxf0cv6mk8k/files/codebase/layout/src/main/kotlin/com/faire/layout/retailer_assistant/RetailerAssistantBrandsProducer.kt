package com.faire.layout.retailer_assistant

import com.faire.brand.reviews.BrandRatingFormatter
import com.faire.brand.reviews.BrandReviewSummaryFetcher.BrandReviewSummary
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.exclusivity.ExclusivityAreaBlockCalculator.BlockedBrands
import com.faire.layout.retailer_assistant.RetailerAssistantBrandMinimumsLoader.BrandMinimumAmounts
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Loader
import com.faire.layout.retailer_assistant.RetailerAssistantOrderedBrandTokensProducer.OrderedBrandTokens
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.RetailerAssistantBrand
import com.faire.proto.data.RetailerAssistantBrand.ShippingAndBenefits.FreeShippingOffer
import com.faire.proto.layout.LayoutBrand
import com.faire.settings.CoreBrandTagSetting
import com.faire.settings.Settings
import com.faire.settings.definitions.RetailerOrBrandOrSessionIdentifier
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTimeZone

/**
 * Assembles each returned brand's record. A timed-out or failed Insider or free-shipping lookup leaves that brand
 * field unset instead of failing the request.
 */
@Singleton
internal class RetailerAssistantBrandsProducer @Inject constructor(
    private val brandRatingFormatter: BrandRatingFormatter,
    private val deliveryEstimator: RetailerAssistantDeliveryEstimator,
    private val clock: Clock,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        returnedBrandsByToken: Map<Token<BRAND>, LayoutBrand>,
        minimumsByBrandToken: Map<Token<BRAND>, BrandMinimumAmounts>,
        reviewSummariesByBrandToken: Map<Token<BRAND>, BrandReviewSummary>,
        localizedDescriptionsByBrandToken: Map<Token<BRAND>, String>,
        @OrderedBrandTokens orderedBrandTokens: Set<Token<BRAND>>,
        deliveryContext: RetailerAssistantDeliveryContext,
        insiderBenefits: Result<Map<Token<BRAND>, ApplicableMembershipBenefits>>,
        freeShippingOffers: Result<Map<Token<BRAND>, List<FreeShippingOffer>>?>,
        exclusivityBlockedBrands: BlockedBrands?,
    ): Map<Token<BRAND>, RetailerAssistantBrand> {
        if (returnedBrandsByToken.isEmpty()) return mapOf()

        val insiderBenefitsByBrandToken =
            RetailerAssistantLoaderResults.getOrRecordUnavailable(insiderBenefits, Loader.INSIDER_BENEFITS)
        val freeShippingOffersByBrandToken =
            RetailerAssistantLoaderResults.getOrRecordUnavailable(freeShippingOffers, Loader.FREE_SHIPPING_OFFERS)

        val allowedBrandTagDefinitions = settings.get(
            identifier = RetailerOrBrandOrSessionIdentifier.FromSessionData(sessionData),
            setting = CoreBrandTagSetting.ALLOWED_BRAND_TAG_DEFINITIONS,
        )
        val currentYear = clock.currentDateTime().withZone(DateTimeZone.UTC).year.toLong()
        return returnedBrandsByToken.mapValues { (brandToken, brand) ->
            RetailerAssistantBrandRecordAssembler.toBrand(
                brand = brand,
                localizedDescription = localizedDescriptionsByBrandToken[brandToken],
                minimums = minimumsByBrandToken[brandToken],
                reviewSummary = reviewSummariesByBrandToken[brandToken],
                rating = brandRatingFormatter.getUnformattedBrandRating(reviewSummariesByBrandToken[brandToken]),
                allowedBrandTagDefinitions = allowedBrandTagDefinitions,
                isFirstOrder = RetailerAssistantFirstOrderCalculator.isFirstOrder(brandToken, orderedBrandTokens),
                currentYear = currentYear,
                deliveryEstimate = deliveryEstimator.estimateBrand(brand, deliveryContext),
                insiderBenefits = insiderBenefitsByBrandToken?.let { benefitsByBrandToken ->
                    benefitsByBrandToken[brandToken] ?: ApplicableMembershipBenefits()
                },
                shippingAndBenefits = freeShippingOffersByBrandToken?.let { offersByBrandToken ->
                    RetailerAssistantBrand.ShippingAndBenefits(
                        freeShippingOffers = offersByBrandToken[brandToken].orEmpty(),
                    )
                },
                exclusivity = exclusivityBlockedBrands?.let { blockedBrands ->
                    RetailerAssistantBrand.Exclusivity(
                        blockingState = blockedBrands.blockingStateFor(brandToken),
                    )
                },
            )
        }
    }
}
