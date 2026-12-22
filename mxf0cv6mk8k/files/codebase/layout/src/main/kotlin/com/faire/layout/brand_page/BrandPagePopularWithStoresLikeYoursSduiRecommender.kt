package com.faire.layout.brand_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.recommendations.PopularWithStoreLikeYourRecommendationService
import com.faire.layout.recommendations.PopularWithStoreLikeYourRecommendationService.Companion.POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES
import com.faire.layout.recommendations.sdui.PslyCarouselBuilder
import com.faire.layout.recommendations.sdui.PslyCarouselData
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Emits the brand-page "popular with stores like yours" carousel as an SDUI [Component] directly.
 *
 * Shares data fetching via [PopularWithStoreLikeYourRecommendationService.resolveCarousel].
 *
 * Also serves the LayoutElement-only brand-page endpoint (`POST /api/v3/layout/brand-page`):
 * [convert] wraps an equivalent [LayoutElement] instead of building the native SDUI component when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint
 * extracts `Component.layoutElement` and would otherwise silently drop this carousel.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
class BrandPagePopularWithStoresLikeYoursSduiRecommender @Inject internal constructor(
    private val popularWithStoreLikeYourRecommendationService: PopularWithStoreLikeYourRecommendationService,
    private val pslyCarouselBuilder: PslyCarouselBuilder,
) : ComponentProducerRecommender<BrandPagePopularWithStoresLikeYoursUpdatedData>(), BrandPageRecommender {
    override val config = RecommenderConfig(
        minTileOverride = POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        carouselGate: BrandPageCarouselGate,
    ): RecommenderData? = carouselGate.produced(
        recommender = this,
        context = context,
    ) {
        resolveUpdatedData(context)
    }

    internal fun resolveUpdatedData(
        context: LayoutCompilerContext,
    ): BrandPagePopularWithStoresLikeYoursUpdatedData? {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return null
        val carousel = popularWithStoreLikeYourRecommendationService.resolveCarousel(
            retailerToken = retailerSessionData.retailerToken,
            currentProductToken = null,
            displayPage = LayoutElement.DisplayPage.BRAND_PAGE,
        ) ?: return null

        return BrandPagePopularWithStoresLikeYoursUpdatedData(
            onClickEventName = carousel.onClickEventName,
            mainText = carousel.mainText,
            recoveryKeys = carousel.productTokens.map { ProductForEnrichment(token = it) },
            settingToAssignOnClientView = carousel.settingToAssignOnClientView,
            hiddenForExperiment = carousel.hiddenForExperiment,
            showSeeMoreCta = carousel.showSeeMoreCta,
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandPagePopularWithStoresLikeYoursUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        return pslyCarouselBuilder.build(
            context = context,
            data = data,
            batch = batch,
        )
    }
}

data class BrandPagePopularWithStoresLikeYoursUpdatedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val mainText: String,
    override val recoveryKeys: List<ProductForEnrichment>,
    override val settingToAssignOnClientView: String?,
    override val hiddenForExperiment: Boolean = false,
    override val showSeeMoreCta: Boolean = false,
) : PslyCarouselData {
    override val type: ComponentType? =
        if (hiddenForExperiment) ComponentType.NO_OP_LAYOUT_ELEMENT else ComponentType.PRODUCT_TILE_CAROUSEL
    override val identifier: String? = null
    override val showVerticalImagery: Boolean? = null
}
