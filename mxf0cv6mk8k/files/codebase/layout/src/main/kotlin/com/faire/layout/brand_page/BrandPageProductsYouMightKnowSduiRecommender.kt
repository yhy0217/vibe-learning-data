package com.faire.layout.brand_page

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.POS_PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.ProductsYouMightKnowRecommendationService
import com.faire.layout.recommendations.ProductsYouMightKnowRecommendationService.Companion.PRODUCTS_YOU_MIGHT_KNOW_MIN_TILES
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
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Emits the brand-page products-you-might-know carousel as an SDUI [Component] directly.
 *
 * Shares data fetching and NUX eligibility checks via [ProductsYouMightKnowRecommendationService].
 *
 * Also serves the legacy LayoutElement-only brand-page endpoint (`POST /api/v3/layout/brand-page`):
 * [convert] wraps an equivalent [com.faire.proto.data.LayoutElement] instead of building the native
 * SDUI component when [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since
 * that endpoint extracts `Component.layoutElement` and would otherwise silently drop this carousel.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
class BrandPageProductsYouMightKnowSduiRecommender @Inject internal constructor(
    private val productsYouMightKnowRecommendationService: ProductsYouMightKnowRecommendationService,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
) : ComponentProducerRecommender<BrandPageProductsYouMightKnowUpdatedData>(), BrandPageRecommender {
    override val config = RecommenderConfig(
        minTileOverride = PRODUCTS_YOU_MIGHT_KNOW_MIN_TILES,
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
    ): BrandPageProductsYouMightKnowUpdatedData? {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return null
        val retailerCreatedAtMillis = context.retailer?.createdAtMillis ?: return null
        val platformId = requestInformationProvider.getIfInScope()?.platformId ?: "web"
        val carousel = productsYouMightKnowRecommendationService.resolveCarousel(
            retailerToken = retailerSessionData.retailerToken,
            retailerCreatedAtMillis = retailerCreatedAtMillis,
            platformId = platformId,
        ) ?: return null

        return BrandPageProductsYouMightKnowUpdatedData(
            onClickEventName = carousel.onClickEventName,
            mainText = carousel.mainText,
            recoveryKeys = carousel.productTokens.map { ProductForEnrichment(token = it) },
        )
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: BrandPageProductsYouMightKnowUpdatedData,
        allRecommenderData: List<RecommenderData>,
    ): BrandPageProductsYouMightKnowUpdatedData? {
        val posVariantPresent = allRecommenderData.any {
            it.onClickEventName?.endsWith(POS_PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX) == true
        }
        return if (posVariantPresent) null else ownData
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandPageProductsYouMightKnowUpdatedData,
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

data class BrandPageProductsYouMightKnowUpdatedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    val mainText: String,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
}
