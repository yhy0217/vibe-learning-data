package com.faire.layout.product_page

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.ProductForEnrichment
import com.faire.layout.isMobileClient
import com.faire.layout.product_page.ProductPageEcoFriendlyRecommendationService.Companion.CAROUSEL_TITLE_STRING_KEY
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommendationSubtitleResolver
import com.faire.layout.recommendations.sdui.RecommenderCarouselCtaButtonResolver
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

private const val EXPLAINED_TITLE_KEY = "layout.api.product.similar-eco-friendly.title.explained"

private const val ECO_FRIENDLY_CAROUSEL_MIN_TILES = 1
private const val SHOP_ALL_STRING_KEY = "layout.server_driven_ui.shop_all"

/**
 * Emits the product-page "eco-friendly products you may like" carousel as an SDUI [Component] directly,
 * resolving its data via [ProductPageEcoFriendlyRecommendationService]. Building the
 * [com.faire.proto.data.CarouselComponent] here instead of through the `LayoutElement` intermediate is
 * what lets its tiles be adapted to [com.faire.proto.tiles.presentation.RenderableProductTile] behind
 * [ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929].
 *
 * Also serves the LayoutElement-only product-page endpoint (`POST /api/layout/product-page`): [convert]
 * wraps an equivalent [LayoutElement] instead of building the native SDUI component when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint extracts
 * `Component.layoutElement` and would otherwise silently drop this carousel.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageEcoFriendlySduiProducerRecommender @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val ecoFriendlyRecommendationService: ProductPageEcoFriendlyRecommendationService,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val carouselCtaButtonResolver: RecommenderCarouselCtaButtonResolver,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val carouselTileParityResolver: ProductPageCarouselTileParityResolver,
    private val recommendationSubtitleResolver: RecommendationSubtitleResolver,
) : ComponentProducerRecommender<ProductPageEcoFriendlySduiData>() {

    override val config = RecommenderConfig(
        minTileOverride = ECO_FRIENDLY_CAROUSEL_MIN_TILES,
    )

    @Produces
    fun produces(context: LayoutCompilerContext, buyModeTreatment: BuyModePdpTreatment?): RecommenderData? {
        return produced(context) {
            val treatment = buyModeTreatment ?: BuyModePdpTreatment.Ineligible
            if (BuyModePdpExperimentPolicy.hideCrossBrand(treatment)) return@produced null
            if (context.sessionData.isLoggedOut) return@produced null
            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return@produced null
            val productToken = context.identifier?.toToken<PRODUCT>() ?: return@produced null

            val carousel = ecoFriendlyRecommendationService.resolveCarousel(
                retailerToken = retailerSessionData.retailerToken,
                productToken = productToken,
                platformId = context.requestInformation.platformId,
            ) ?: return@produced null

            ProductPageEcoFriendlySduiData(
                buyModeTreatment = treatment,
                onClickEventName = carousel.onClickEventName,
                ctaLink = carousel.ctaLink,
                recoveryKeys = carousel.productTokens.map { ProductForEnrichment(token = it) },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageEcoFriendlySduiData,
        batch: TileBatch,
    ): List<Component> {
        val title = stringTranslator.get(CAROUSEL_TITLE_STRING_KEY)

        if (context.convertToLegacyLayoutElementComponents) {
            return BuyModePdpExperimentPolicy.withExposure(
                components = listOf(
                    genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                        layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                            context = context,
                            data = data,
                            batch = batch,
                            mainText = title,
                            placement = BOTTOM,
                            ctaLink = data.ctaLink,
                        ),
                        requestId = context.requestId,
                    ).toLegacyComponent(),
                ),
                treatment = data.buyModeTreatment,
            )
        }

        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val isMobile = context.requestInformation.isMobileClient
        val showXLargeTile = carouselTileParityResolver.showXLargeTile(context)
        val explainedTitle = recommendationSubtitleResolver.resolve(context) {
            stringTranslator.get(EXPLAINED_TITLE_KEY)
        }
        return BuyModePdpExperimentPolicy.withExposure(
            components = productCarouselBuilder.buildProductCarousel(
                context = context,
                data = data,
                batch = batch,
                title = explainedTitle.text ?: title,
                onView = explainedTitle.onView,
                componentName = data.onClickEventName,
                componentContainerData = ComponentContainerDefinitionConverter
                    .getProductComponentContainerData(data.onClickEventName),
                carouselStyle = ProductPageCarouselStyleResolver.carouselStyle(isMobileApp, showXLargeTile),
                componentContainerStyle = ProductPageCarouselStyleResolver.componentContainerStyle(isMobileApp),
                legacyCtaButton = carouselCtaButtonResolver.resolve(
                    isMobile = isMobile,
                    ctaText = null,
                    ctaLink = data.ctaLink,
                ),
                slateActionFallbackLabel = stringTranslator.get(SHOP_ALL_STRING_KEY),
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

internal data class ProductPageEcoFriendlySduiData(
    val buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    override val recommenderClassName: String? = null,
    override val onClickEventName: String,
    val ctaLink: String,
    override val recoveryKeys: List<ProductForEnrichment>,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
    override val placement: LayoutElement.Placement? = BOTTOM
}
