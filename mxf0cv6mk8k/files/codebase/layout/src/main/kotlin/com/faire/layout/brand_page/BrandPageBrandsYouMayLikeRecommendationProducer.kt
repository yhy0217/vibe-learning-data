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

data class BrandPageBrandsYouMayLikeRecommendation(
    val recommendation: BrandsYouMayLikeRecommendationService.Recommendation?,
) {
    companion object {
        val NONE = BrandPageBrandsYouMayLikeRecommendation(recommendation = null)
    }
}

/**
 * Fetches the existing "brands you may like" similar brands in their own graph node, so the search runs in parallel
 * with [BrandPageBrandsYouMayLikeWithProductsRecommendationProducer] and the referral tile's brands-service call.
 * [BrandPageBrandsYouMayLikeSduiRecommender] combines them.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
class BrandPageBrandsYouMayLikeRecommendationProducer @Inject internal constructor(
    private val brandsYouMayLikeRecommendationService: BrandsYouMayLikeRecommendationService,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
) : Producer {

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        carouselGate: BrandPageCarouselGate,
    ): BrandPageBrandsYouMayLikeRecommendation {
        if (!carouselGate.shouldProduceCarouselData(context, BrandPageBrandsYouMayLikeSduiRecommender::class)) {
            return BrandPageBrandsYouMayLikeRecommendation.NONE
        }
        RetailerSessionData.fromSessionData(context.sessionData) ?: return BrandPageBrandsYouMayLikeRecommendation.NONE

        return BrandPageBrandsYouMayLikeRecommendation(
            brandsYouMayLikeRecommendationService.resolveRecommendation(
                context = context,
                platformId = requestInformationProvider.getIfInScope()?.platformId ?: "web",
                minimumSimilarBrands = context.typedRequest<BrandPageLayoutRequest>()?.minimumSimilarBrands
                    ?: MIN_BYML_SIMILAR_BRANDS,
                includeProducts = false,
            ),
        )
    }
}
