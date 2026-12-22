package com.faire.layout.pages.cart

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

private const val CART_PAGE_PRODUCTS_YOU_MAY_LIKE_MIN_TILES = 5

/**
 * Emits the cart-page "Products You May Like" carousel as an SDUI [Component] directly, using
 * [CartPageProductsYouMayLikeRecommendationService.resolveCarousel] for data fetching, real-time
 * ranking, and promotional-event takeover resolution.
 */
@Singleton
@TagProductArea(ProductArea.CART)
class CartPageProductsYouMayLikeSduiProducerRecommender @Inject internal constructor(
    private val recommendationService: CartPageProductsYouMayLikeRecommendationService,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : ComponentProducerRecommender<CartPageProductsYouMayLikeUpdatedData>() {

    override val config = RecommenderConfig(
        minTileOverride = CART_PAGE_PRODUCTS_YOU_MAY_LIKE_MIN_TILES,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (RetailerSessionData.fromSessionData(context.sessionData) == null) return@produced null

            val carousel = recommendationService.resolveCarousel(context) ?: return@produced null

            CartPageProductsYouMayLikeUpdatedData(
                onClickEventName = carousel.onClickEventName,
                mainText = carousel.mainText,
                recoveryKeys = carousel.productTokens.map { ProductForEnrichment(token = it) },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: CartPageProductsYouMayLikeUpdatedData,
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

data class CartPageProductsYouMayLikeUpdatedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    val mainText: String,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
}
