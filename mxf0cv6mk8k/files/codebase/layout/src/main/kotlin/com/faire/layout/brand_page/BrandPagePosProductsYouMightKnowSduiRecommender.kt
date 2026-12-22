package com.faire.layout.brand_page

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.pos.api.PointOfSaleProductRecommendationsService.Companion.POS_PRODUCTS_YOU_MIGHT_KNOW_MIN_PRODUCTS
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.PosProductsYouMightKnowRecommendationService
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Emits the brand-page POS "products you might know" carousel as an SDUI [Component] directly,
 * sharing data fetching and POS-link eligibility checks via
 * [PosProductsYouMightKnowRecommendationService].
 *
 * Also serves the LayoutElement-only brand-page endpoint (`POST /api/v3/layout/brand-page`):
 * [convert] wraps an equivalent [com.faire.proto.data.LayoutElement] instead of building the native
 * SDUI component when [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since
 * that endpoint extracts `Component.layoutElement` and would otherwise silently drop this carousel.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
class BrandPagePosProductsYouMightKnowSduiRecommender @Inject internal constructor(
    private val posProductsYouMightKnowRecommendationService: PosProductsYouMightKnowRecommendationService,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
) : ComponentProducerRecommender<BrandPagePosProductsYouMightKnowUpdatedData>(), BrandPageRecommender {
    override val config = RecommenderConfig(
        minTileOverride = POS_PRODUCTS_YOU_MIGHT_KNOW_MIN_PRODUCTS,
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
    ): BrandPagePosProductsYouMightKnowUpdatedData? {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return null
        val platformId = requestInformationProvider.getIfInScope()?.platformId ?: "web"
        val carousel = posProductsYouMightKnowRecommendationService.resolveCarousel(
            retailerToken = retailerSessionData.retailerToken,
            platformId = platformId,
        ) ?: return null

        return BrandPagePosProductsYouMightKnowUpdatedData(
            onClickEventName = carousel.onClickEventName,
            mainText = carousel.mainText,
            recoveryKeys = carousel.productTokens.map { ProductForEnrichment(token = it) },
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandPagePosProductsYouMightKnowUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()
        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = data.mainText,
                        placement = BOTTOM,
                        loggingData = ComponentLoggingData(
                            componentContainerDefinition = ComponentContainerDefinitionConverter
                                .getComponentContainerDefinition(componentName),
                        ),
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }
        val renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
        )
        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = data.mainText,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor,
            ),
        )
    }
}

data class BrandPagePosProductsYouMightKnowUpdatedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    val mainText: String,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
}
