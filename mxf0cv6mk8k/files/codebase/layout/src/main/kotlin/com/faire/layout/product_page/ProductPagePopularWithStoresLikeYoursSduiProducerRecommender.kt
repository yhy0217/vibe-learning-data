package com.faire.layout.product_page

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ProductForEnrichment
import com.faire.layout.recommendations.PopularWithStoreLikeYourRecommendationService
import com.faire.layout.recommendations.PopularWithStoreLikeYourRecommendationService.Companion.POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES
import com.faire.layout.recommendations.sdui.PslyCarouselBuilder
import com.faire.layout.recommendations.sdui.PslyCarouselData
import com.faire.layout.recommendations.sdui.RecommendationSubtitleResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val EXPLANATION_KEY = "layout.api.popular_with_stores_like_yours_carousel.explanation"

/**
 * Emits the product-page "popular with stores like yours" carousel as an SDUI [Component] directly,
 * fetching its data via [PopularWithStoreLikeYourRecommendationService.resolveCarousel].
 *
 * Also serves the LayoutElement-only product-page endpoint (`POST /api/layout/product-page`):
 * [convert] wraps an equivalent [LayoutElement] instead of building the native SDUI component when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint
 * extracts `Component.layoutElement` and would otherwise silently drop this carousel.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPagePopularWithStoresLikeYoursSduiProducerRecommender @Inject constructor(
    private val popularWithStoreLikeYourRecommendationService: PopularWithStoreLikeYourRecommendationService,
    private val pslyCarouselBuilder: PslyCarouselBuilder,
    private val carouselTileParityResolver: ProductPageCarouselTileParityResolver,
    private val recommendationSubtitleResolver: RecommendationSubtitleResolver,
    private val stringTranslator: StringTranslator,
) : ComponentProducerRecommender<ProductPagePopularWithStoresLikeYoursSduiUpdatedData>() {

    override val config = RecommenderConfig(
        minTileOverride = POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES,
    )

    @Produces
    fun produces(context: LayoutCompilerContext, buyModeTreatment: BuyModePdpTreatment?): RecommenderData? {
        return produced(context) {
            val treatment = buyModeTreatment ?: BuyModePdpTreatment.Ineligible
            if (BuyModePdpExperimentPolicy.hideCrossBrand(treatment)) return@produced null

            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return@produced null
            val productToken = context.identifier?.toToken<PRODUCT>() ?: return@produced null
            val carousel = popularWithStoreLikeYourRecommendationService.resolveCarousel(
                retailerToken = retailerSessionData.retailerToken,
                currentProductToken = productToken,
                displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
            ) ?: return@produced null

            ProductPagePopularWithStoresLikeYoursSduiUpdatedData(
                buyModeTreatment = treatment,
                onClickEventName = carousel.onClickEventName,
                mainText = carousel.mainText,
                recoveryKeys = carousel.productTokens.map { ProductForEnrichment(token = it) },
                settingToAssignOnClientView = carousel.settingToAssignOnClientView,
                hiddenForExperiment = carousel.hiddenForExperiment,
                showSeeMoreCta = carousel.showSeeMoreCta,
                isPredictedGnn = carousel.isPredictedGnn,
            )
        }
    }

    /**
     * The insider-discount carousel and this one occupy the same product-page slot, so yield whenever
     * that carousel rendered.
     */
    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: ProductPagePopularWithStoresLikeYoursSduiUpdatedData,
        allRecommenderData: List<RecommenderData>,
    ): ProductPagePopularWithStoresLikeYoursSduiUpdatedData? {
        return if (ProductPageInsiderDiscountCarouselSwapResolver.isInsiderDiscountCarouselPresent(allRecommenderData)) null else ownData
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPagePopularWithStoresLikeYoursSduiUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        return pslyCarouselBuilder.build(
            context = context,
            data = data,
            batch = batch,
            carouselStyle = { isMobileApp ->
                productPageCarouselStyle(isMobileApp, carouselTileParityResolver.showXLargeTile(context))
            },
            componentContainerStyle = ::productPageCarouselContainerStyle,
            subtitle = {
                if (data.isPredictedGnn) {
                    null
                } else {
                    recommendationSubtitleResolver.resolve(context) { stringTranslator.get(EXPLANATION_KEY) }
                }
            },
            wrapComponents = { components ->
                BuyModePdpExperimentPolicy.withExposure(
                    components = components,
                    treatment = data.buyModeTreatment,
                )
            },
        )
    }
}

/**
 * Carousel chrome the legacy
 * [com.faire.layout.server_driven_ui_converters.components.SDUICarouselComponentConverter] renders for a
 * product-page product carousel: unset tile spacing, primary navigation control, default loop, and the
 * standard tile widths, with the web `xLargeAndAbove` removed unless the tile parity experiment restores it.
 */
private fun productPageCarouselStyle(
    isMobileApp: Boolean,
    showXLargeTile: Boolean,
): SDUICarouselComponentFactory.StyleSpec =
    ProductPageCarouselStyleResolver.carouselStyle(isMobileApp, showXLargeTile).copy(
        tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Unset,
    )

private fun productPageCarouselContainerStyle(
    isMobileApp: Boolean,
): SDUIComponentContainerFactory.ComponentContainerStyleSpec =
    SDUIComponentContainerFactory.ComponentContainerStyleSpec(
        horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
            if (isMobileApp) {
                ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE)
            } else {
                ResponsiveSpacing(desktopAndAbove = Spacing.SPACING_NONE, tabletAndAbove = Spacing.R)
            },
        ),
    )

internal data class ProductPagePopularWithStoresLikeYoursSduiUpdatedData(
    val buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val mainText: String,
    override val recoveryKeys: List<ProductForEnrichment>,
    override val settingToAssignOnClientView: String?,
    override val hiddenForExperiment: Boolean = false,
    override val showSeeMoreCta: Boolean = false,
    val isPredictedGnn: Boolean = false,
) : PslyCarouselData {
    override val type: ComponentType? =
        if (hiddenForExperiment) ComponentType.NO_OP_LAYOUT_ELEMENT else ComponentType.PRODUCT_TILE_CAROUSEL
    override val identifier: String? = null
    override val showVerticalImagery: Boolean? = null
}
