package com.faire.layout.product_page

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.PDP_RECENTLY_VIEWED
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_page.ProductPageRecentlyViewedRecommendationService.Companion.MIN_ELEMENTS_PER_CAROUSEL
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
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
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Serves the product-page "recently viewed" carousel, emitting the SDUI
 * [com.faire.proto.data.CarouselComponent] directly instead of going through the `LayoutElement`
 * intermediate, which is what lets its tiles be adapted to
 * [com.faire.proto.tiles.presentation.RenderableProductTile] behind
 * [ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929].
 *
 * Also serves the legacy LayoutElement product-page endpoint: [convert] wraps an equivalent
 * [LayoutElement] instead of building the native SDUI component when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint extracts
 * `Component.layoutElement`.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageRecentlyViewedSduiProducerRecommender @Inject constructor(
    private val recentlyViewedRecommendationService: ProductPageRecentlyViewedRecommendationService,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val stringTranslator: StringTranslator,
    private val carouselTileParityResolver: ProductPageCarouselTileParityResolver,
) : ComponentProducerRecommender<ProductPageRecentlyViewedSduiData>() {

    override val config = RecommenderConfig(
        minTileOverride = MIN_ELEMENTS_PER_CAROUSEL,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
                ?: return@produced null

            val tokensToShow = recentlyViewedRecommendationService.resolveProductTokens(
                retailerToken = retailerSessionData.retailerToken,
                currentProductToken = context.product?.token,
            ) ?: return@produced null

            ProductPageRecentlyViewedSduiData(
                onClickEventName = "${context.requestInformation.platformId}$PDP_RECENTLY_VIEWED",
                recoveryKeys = tokensToShow.map { ProductForEnrichment(token = it.toToken()) },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageRecentlyViewedSduiData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName
        val title = stringTranslator.get(CAROUSEL_TITLE_STRING_KEY)

        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = title,
                        placement = LayoutElement.Placement.BOTTOM,
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }

        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val showXLargeTile = carouselTileParityResolver.showXLargeTile(context)
        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = title,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            carouselStyle = ProductPageCarouselStyleResolver.carouselStyle(isMobileApp, showXLargeTile),
            componentContainerStyle = ProductPageCarouselStyleResolver.componentContainerStyle(isMobileApp),
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor(context),
            ),
        )
    }

    private fun renderableTileAdaptor(context: LayoutCompilerContext): RenderableProductTileAdaptor? =
        renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
        )

    companion object {
        const val CAROUSEL_TITLE_STRING_KEY = "layout.api.product.recently-viewed.title-sentence-case"
    }
}

internal data class ProductPageRecentlyViewedSduiData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
    override val placement: LayoutElement.Placement? = LayoutElement.Placement.BOTTOM
}
