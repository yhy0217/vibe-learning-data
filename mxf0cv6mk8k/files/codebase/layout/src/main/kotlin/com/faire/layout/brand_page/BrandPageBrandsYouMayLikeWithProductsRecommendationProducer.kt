package com.faire.layout.brand_page

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.layout.brand_page.BrandsYouMayLikeRecommendationService.Companion.MIN_BYML_SIMILAR_BRANDS
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandPageLayoutRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

data class BrandPageBrandsYouMayLikeWithProductsRecommendation(
    val recommendation: BrandsYouMayLikeRecommendationService.Recommendation?,
) {
    companion object {
        val NONE = BrandPageBrandsYouMayLikeWithProductsRecommendation(recommendation = null)
    }
}

/**
 * Fetches the "brands you may like" similar brands together with their products. The immersive brand tile is built
 * from this search, and whether it has enough results decides eligibility in both experiment arms.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
class BrandPageBrandsYouMayLikeWithProductsRecommendationProducer @Inject internal constructor(
    private val brandsYouMayLikeRecommendationService: BrandsYouMayLikeRecommendationService,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
) : Producer {

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        carouselGate: BrandPageCarouselGate,
    ): BrandPageBrandsYouMayLikeWithProductsRecommendation {
        if (
            context.convertToLegacyLayoutElementComponents ||
            !carouselGate.shouldProduceCarouselData(context, BrandPageBrandsYouMayLikeSduiRecommender::class)
        ) {
            return BrandPageBrandsYouMayLikeWithProductsRecommendation.NONE
        }
        RetailerSessionData.fromSessionData(context.sessionData) ?: return BrandPageBrandsYouMayLikeWithProductsRecommendation.NONE

        return BrandPageBrandsYouMayLikeWithProductsRecommendation(
            brandsYouMayLikeRecommendationService.resolveRecommendation(
                context = context,
                platformId = requestInformationProvider.getIfInScope()?.platformId ?: "web",
                minimumSimilarBrands = context.typedRequest<BrandPageLayoutRequest>()?.minimumSimilarBrands
                    ?: MIN_BYML_SIMILAR_BRANDS,
                includeProducts = true,
            ),
        )
    }
}
