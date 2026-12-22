package com.faire.layout.product_page

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.ProductsYouMightKnowRecommendationService
import com.faire.layout.recommendations.ProductsYouMightKnowRecommendationService.Companion.PRODUCTS_YOU_MIGHT_KNOW_MIN_TILES
import com.faire.layout.recommendations.sdui.RecommendationSubtitleResolver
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
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val EXPLANATION_KEY = "layout.api.products_you_might_know_carousel.explanation"

/**
 * Serves the product-page products-you-might-know carousel, emitting the SDUI
 * [com.faire.proto.data.CarouselComponent] directly instead of going through the `LayoutElement`
 * intermediate, which is what lets its tiles be adapted to
 * [com.faire.proto.tiles.presentation.RenderableProductTile] behind
 * [ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929].
 *
 * The carousel resolves through [ProductsYouMightKnowRecommendationService], which owns the NUX
 * eligibility checks and the `onClickEventName`. It is only served to signed-in retailers, and
 * [finalAdjustment] cedes the slot to the insider-discount carousel when that one is on the page.
 *
 * Also serves the legacy LayoutElement product-page endpoint: [convert] wraps an equivalent
 * [LayoutElement] instead of building the native SDUI component when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint extracts
 * `Component.layoutElement`.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageProductsYouMightKnowSduiProducerRecommender @Inject constructor(
    private val productsYouMightKnowRecommendationService: ProductsYouMightKnowRecommendationService,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val carouselTileParityResolver: ProductPageCarouselTileParityResolver,
    private val recommendationSubtitleResolver: RecommendationSubtitleResolver,
    private val stringTranslator: StringTranslator,
) : ComponentProducerRecommender<ProductPageProductsYouMightKnowSduiData>() {

    override val config = RecommenderConfig(
        minTileOverride = PRODUCTS_YOU_MIGHT_KNOW_MIN_TILES,
    )

    @Produces
    fun produces(context: LayoutCompilerContext, buyModeTreatment: BuyModePdpTreatment?): RecommenderData? {
        return produced(context) {
            val treatment = buyModeTreatment ?: BuyModePdpTreatment.Ineligible
            if (BuyModePdpExperimentPolicy.hideCrossBrand(treatment)) return@produced null
            if (context.sessionData.isLoggedOut) return@produced null
            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
                ?: return@produced null

            val currentProductToken = context.identifier?.toToken<PRODUCT>() ?: return@produced null
            val retailerCreatedAtMillis = context.retailer?.createdAtMillis ?: return@produced null

            val carousel = productsYouMightKnowRecommendationService.resolveCarousel(
                retailerToken = retailerSessionData.retailerToken,
                retailerCreatedAtMillis = retailerCreatedAtMillis,
                platformId = context.requestInformation.platformId,
                currentProductToken = currentProductToken,
            ) ?: return@produced null

            ProductPageProductsYouMightKnowSduiData(
                buyModeTreatment = treatment,
                onClickEventName = carousel.onClickEventName,
                mainText = carousel.mainText,
                recoveryKeys = carousel.productTokens.map { ProductForEnrichment(token = it) },
            )
        }
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: ProductPageProductsYouMightKnowSduiData,
        allRecommenderData: List<RecommenderData>,
    ): ProductPageProductsYouMightKnowSduiData? {
        return if (ProductPageInsiderDiscountCarouselSwapResolver.isInsiderDiscountCarouselPresent(allRecommenderData)) null else ownData
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageProductsYouMightKnowSduiData,
        batch: TileBatch,
    ): List<Component> {
        if (context.convertToLegacyLayoutElementComponents) {
            return BuyModePdpExperimentPolicy.withExposure(
                components = listOf(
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
                ),
                treatment = data.buyModeTreatment,
            )
        }

        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val showXLargeTile = carouselTileParityResolver.showXLargeTile(context)
        val explanation = recommendationSubtitleResolver.resolve(context) { stringTranslator.get(EXPLANATION_KEY) }
        return BuyModePdpExperimentPolicy.withExposure(
            components = productCarouselBuilder.buildProductCarousel(
                context = context,
                data = data,
                batch = batch,
                title = data.mainText,
                subtitle = explanation.text,
                onView = explanation.onView,
                componentName = data.onClickEventName,
                componentContainerData = ComponentContainerDefinitionConverter
                    .getProductComponentContainerData(data.onClickEventName),
                carouselStyle = ProductPageCarouselStyleResolver.carouselStyle(isMobileApp, showXLargeTile),
                componentContainerStyle = ProductPageCarouselStyleResolver.componentContainerStyle(isMobileApp),
                tileRendering = ProductTileRenderingSpec(
                    renderableTileAdaptor = renderableTileAdaptor(context),
                ),
            ),
            treatment = data.buyModeTreatment,
        )
    }

    private fun renderableTileAdaptor(context: LayoutCompilerContext): RenderableProductTileAdaptor? =
        renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
        )
}

internal data class ProductPageProductsYouMightKnowSduiData(
    val buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    override val recommenderClassName: String? = null,
    override val onClickEventName: String,
    val mainText: String,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
    override val placement: LayoutElement.Placement? = BOTTOM
}
