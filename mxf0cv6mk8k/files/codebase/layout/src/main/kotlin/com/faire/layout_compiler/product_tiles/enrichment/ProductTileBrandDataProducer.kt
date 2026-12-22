package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.enrichment.brands.EnrichmentBrand
import com.faire.enrichment.brands.producers.DisplayableBrandMinimumOrderAmountByBrandToken
import com.faire.enrichment.products.producers.FaireFundedPromoAndEuropeanLocalDiscount
import com.faire.layout.product_tiles.presentation.ProductTileBrandData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingReason
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * [ProductTileBrandData.location] carries the brand's raw based-in location, not a label. Rendering resolves the label
 * with [com.faire.enrichment.products.producers.BrandLocationLabelResolver] and shows it only when the container's
 * policy sets `showBrandBasedInCity`.
 */
@Singleton
@RunOnRequestThread
internal class ProductTileBrandDataProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        brandsByToken: Map<Token<BRAND>, EnrichmentBrand>,
        @DisplayableBrandMinimumOrderAmountByBrandToken
        minimumOrderAmountByBrandToken: Map<Token<BRAND>, FaireMoney?>,
        brandReviewsByBrandToken: Map<Token<BRAND>, BrandReviewData>,
        insiderBenefitsByToken: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        catalogPromotionsByBrandToken: Map<Token<BRAND>, List<BrandPromoCollection>>,
        faireFundedPromosAndEuropeanLocalDiscounts: Map<Token<BRAND>, FaireFundedPromoAndEuropeanLocalDiscount>,
        freeShippingReasonsByBrandToken: Map<Token<BRAND>, FreeShippingReason>,
    ): Map<Token<BRAND>, ProductTileBrandData> {
        return brandsByToken.mapValues { (token, brand) ->
            val faireFundedPromoAndEuropeanLocalDiscount = faireFundedPromosAndEuropeanLocalDiscounts[token]
            ProductTileBrandData(
                token = token,
                name = brand.name,
                location = brand.toBrandLocation(),
                minimumOrderAmount = minimumOrderAmountByBrandToken.getValue(token),
                avgBrandReviewRating = brandReviewsByBrandToken[token]?.avgRating,
                insiderBenefits = insiderBenefitsByToken[token],
                catalogPromotions = catalogPromotionsByBrandToken[token].orEmpty(),
                faireFundedPromo = faireFundedPromoAndEuropeanLocalDiscount?.faireFundedPromo,
                europeanLocalDiscount = faireFundedPromoAndEuropeanLocalDiscount?.europeanLocalDiscount,
                freeShippingReason = freeShippingReasonsByBrandToken[token],
                fulfilledByFaireStatus = brand.fulfilledByFaireStatus,
            )
        }
    }
}
