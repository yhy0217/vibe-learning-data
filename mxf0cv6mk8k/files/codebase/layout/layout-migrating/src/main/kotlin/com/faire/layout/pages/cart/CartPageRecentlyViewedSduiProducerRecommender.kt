package com.faire.layout.pages.cart

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Singleton

// Mirrors the cart-carousel minimum enforced by CartPageLayoutElementRecommender for the legacy
// recommender, so the modern recommender applies the same tile-count cutoff.
private const val CART_PAGE_CAROUSEL_MIN_TILES = 3

/**
 * Emits the cart-page recently-viewed product carousel as an SDUI [Component] directly, without
 * going through the [com.faire.proto.data.LayoutElement] intermediate.
 *
 * Product tokens and copy come from [CartPageRecentlyViewedRecommendationService.resolveCarousel].
 */
@Singleton
@TagProductArea(ProductArea.CART)
class CartPageRecentlyViewedSduiProducerRecommender @Inject internal constructor(
    private val cartPageRecentlyViewedRecommendationService: CartPageRecentlyViewedRecommendationService,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : ComponentProducerRecommender<CartPageRecentlyViewedData>() {

    override val config = RecommenderConfig(
        minTileOverride = CART_PAGE_CAROUSEL_MIN_TILES,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return@produced null

            val carousel = cartPageRecentlyViewedRecommendationService.resolveCarousel(
                retailerToken = retailerSessionData.retailerToken,
                isMultiUserRetailer = context.isMultiUserRetailer,
                sourceName = getRecommenderClassName(),
            ) ?: return@produced null

            CartPageRecentlyViewedData(
                onClickEventName = carousel.onClickEventName,
                mainText = carousel.mainText,
                recoveryKeys = carousel.productTokens.map { ProductForEnrichment(token = it.toToken()) },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: CartPageRecentlyViewedData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName!!
        val isMobileApp = context.platform == LayoutElement.Platform.APP
        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = data.mainText,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            carouselStyle = if (isMobileApp) null else CartListWebCarouselStyle.PRODUCT_CAROUSEL,
            componentContainerStyle = if (isMobileApp) null else CartListWebCarouselStyle.CONTAINER,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor(context),
            ),
        )
    }

    private fun renderableTileAdaptor(context: LayoutCompilerContext): RenderableProductTileAdaptor? =
        renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
        )
}

data class CartPageRecentlyViewedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    val mainText: String,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
}
