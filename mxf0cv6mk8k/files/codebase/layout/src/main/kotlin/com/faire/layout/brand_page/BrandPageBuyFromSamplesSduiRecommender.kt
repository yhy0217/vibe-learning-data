package com.faire.layout.brand_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyEvaluateOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.BuyFromSamplesRecommendationService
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
import com.faire.layout_compiler.typedRequest
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.NOT_BOTTOM_CAROUSELS
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Tile.ProductTileVariant.EVALUATE_TILE
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val BRAND_PAGE_BUY_FROM_SAMPLES_CAROUSEL_ON_CLICK_EVENT_NAME =
    OnClickEventNames.BRAND_PAGE_BUY_FROM_SAMPLES_CAROUSEL
private const val CAROUSEL_TITLE_STRING_KEY = "layout.brand_page_buy_from_samples.main_text"

private const val BUY_FROM_SAMPLES_MIN_TILES = 1

/**
 * Emits the brand-page buy-from-samples carousel as an SDUI [Component] directly, fetching products
 * via [BuyFromSamplesRecommendationService.resolveCarousel].
 *
 * Also serves the LayoutElement-only brand-page endpoint (`POST /api/v3/layout/brand-page`):
 * [convert] wraps an equivalent [LayoutElement] instead of building the native SDUI component when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint
 * extracts `Component.layoutElement`. The element carries the service-resolved
 * [LayoutElement.Type] raw (`HIGHLIGHTED_PRODUCTS_CAROUSEL` for lean-tile requests):
 * [BrandPageLayoutFetcher] swaps the outgoing type to `BUY_FROM_SAMPLES_CAROUSEL` by
 * `onClickEventName` on the way out.
 */
@Singleton
@TagProductArea(ProductArea.SAMPLES_RETAILER)
class BrandPageBuyFromSamplesSduiRecommender @Inject internal constructor(
    private val buyFromSamplesRecommendationService: BuyFromSamplesRecommendationService,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val stringTranslator: StringTranslator,
) : ComponentProducerRecommender<BrandPageBuyFromSamplesUpdatedData>(), BrandPageRecommender {

    override val config = RecommenderConfig(
        minTileOverride = BUY_FROM_SAMPLES_MIN_TILES,
        badgeRenderingConfigOverride = LegacyRenderingConfig.EVALUATE,
        productTilePolicy = productTilePolicy { applyEvaluateOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
                ?: return@produced null

            val retailerToken = context.retailerTokenOptional ?: return@produced null
            val useLeanProductTiles =
                context.typedRequest<BrandPageLayoutRequest>()!!.carouselsToReturn == NOT_BOTTOM_CAROUSELS
            val carousel = buyFromSamplesRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                brandToken = context.brandPageToken,
                retailerSessionData = retailerSessionData,
                useLeanProductTiles = useLeanProductTiles,
            ) ?: return@produced null

            BrandPageBuyFromSamplesUpdatedData(
                onClickEventName = BRAND_PAGE_BUY_FROM_SAMPLES_CAROUSEL_ON_CLICK_EVENT_NAME,
                recoveryKeys = carousel.productTokens.map { ProductForEnrichment(token = it) },
                carouselType = carousel.carouselType,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandPageBuyFromSamplesUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName!!
        val title = stringTranslator.get(CAROUSEL_TITLE_STRING_KEY)

        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = title,
                        placement = LayoutElement.Placement.TOP,
                        type = data.carouselType!!,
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
            title = title,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            // Match legacy HIGHLIGHTED_PRODUCTS_CAROUSEL conversion (LeanProductTile → EVALUATE_TILE
            // productTile without brand info), not the default discovery-tile-with-brand web path.
            variant = EVALUATE_TILE,
            tileRendering = ProductTileRenderingSpec(
                includeBrandInfo = false,
                renderableTileAdaptor = renderableTileAdaptor,
            ),
        )
    }
}

data class BrandPageBuyFromSamplesUpdatedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
    val carouselType: LayoutElement.Type? = null,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
}
