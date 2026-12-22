package com.faire.layout.product_page

import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.events.ComponentContainerData
import com.faire.layout.OnClickEventNames.MINI_BRAND_BESTSELLERS_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.policy.applyEvaluateOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommendationSubtitleResolver
import com.faire.layout.recommendations.sdui.RecommenderCarouselCtaButtonResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig.EVALUATE_BESTSELLERS_FOCUS
import com.faire.search.SearchBrandProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val EXPLANATION_KEY = "layout.mini_brand_shop.bestsellers_carousel.explanation"
private const val CTA_KEY = "layout.mini_brand_shop.bestsellers_carousel.cta_text"

/**
 * Brand bestsellers carousel on the PDP mini shop, shown to new-to-brand retailers (zero completed orders with the
 * brand) in place of the collection carousel. The products (retrieved via
 * [SearchBrandProductsClient.searchBrandProducts] against the brand's Bestsellers category) and the eligibility
 * check live in [MiniShopBrandBestsellersCarouselGate], which only hands over the slot when there are enough
 * bestsellers to fill the carousel.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class ProductPageMiniShopBrandBestsellersSduiProducerRecommender @Inject constructor(
    private val miniShopBrandBestsellersCarouselGate: MiniShopBrandBestsellersCarouselGate,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val stringTranslator: StringTranslator,
    private val carouselCtaButtonResolver: RecommenderCarouselCtaButtonResolver,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val recommendationSubtitleResolver: RecommendationSubtitleResolver,
    private val layoutPlanProvider: MiniShopLayoutPlanProvider,
) : ComponentProducerRecommender<BrandBestsellersUpdatedData>() {

    override val config = RecommenderConfig(
        badgeRenderingConfigOverride = EVALUATE_BESTSELLERS_FOCUS,
        productTilePolicy = productTilePolicy { applyEvaluateOverlay() },
    )

    private val componentContainerData = ComponentContainerData.forProduct(
        productSurfaceContainer = ProductSurfaceContainer.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL,
        productContainerVariant = ProductContainerVariant.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_BESTSELLERS,
    )

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        buyModeTreatment: BuyModePdpTreatment?,
        bestsellersDecision: MiniShopBestsellersDecision,
    ): RecommenderData? {
        return produced(context) {
            val treatment = buyModeTreatment ?: BuyModePdpTreatment.Ineligible
            val request = context.typedRequest<ProductPageLayoutRequest>() ?: return@produced null
            if (request.isSDUI != true) return@produced null

            if (context.retailerTokenOptional == null) return@produced null
            val brandToken = context.brand?.token?.toToken<BRAND>() ?: return@produced null

            val journey = BuyModePdpExperimentPolicy.treatmentJourney(treatment)
            val products = if (journey != null) {
                if (journey != BuyModeJourney.NewToBrand) return@produced null

                miniShopBrandBestsellersCarouselGate.fetchBestsellerProducts(context) ?: return@produced null
            } else {
                bestsellersDecision.eligibleProducts() ?: return@produced null
            }

            val ctaLink = urlFactoryBuilderProvider
                .get()
                .build(viewOnTheWeb = true)
                .brandPageWithBestsellers(brandToken)
                .toString()
            val showVerticalImagery = shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken)
            val recoveryKeys = products.productTokens.map { productToken ->
                ProductForEnrichment(
                    token = productToken,
                    postSlottingCandidateSetId = products.postSlottingCandidateSetId,
                )
            }

            BrandBestsellersUpdatedData(
                buyModeTreatment = treatment,
                recommenderClassName = getRecommenderClassName(),
                recoveryKeys = recoveryKeys,
                ctaLink = ctaLink,
                showVerticalImagery = showVerticalImagery.takeIf { it },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandBestsellersUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val hasKnownTreatmentJourney = BuyModePdpExperimentPolicy.treatmentJourney(data.buyModeTreatment) != null
        val ctaText = stringTranslator.get(CTA_KEY)
        val explanation = recommendationSubtitleResolver.resolve(context) { stringTranslator.get(EXPLANATION_KEY) }
        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = stringTranslator.get("layout.mini_brand_shop.bestsellers_carousel.main_text"),
            subtitle = explanation.text,
            onView = explanation.onView + BuyModePdpExperimentPolicy.onView(data.buyModeTreatment),
            componentName = MINI_BRAND_BESTSELLERS_CAROUSEL,
            componentContainerData = componentContainerData,
            variant = ProductTileVariant.EVALUATE_TILE,
            componentContainerStyle = componentContainerStyle(isMobileApp),
            ctaButton = if (hasKnownTreatmentJourney || isMobileApp) {
                null
            } else {
                SDUIButton(
                    button = ButtonUIElement(
                        label = ctaText,
                        variant = ButtonUIElement.ButtonVariant.TERTIARY,
                    ),
                    onClick = listOf(Action(navigate = NavigateAction(link = data.ctaLink))),
                )
            },
            legacyCtaButton = if (hasKnownTreatmentJourney) {
                carouselCtaButtonResolver.resolve(
                    isMobile = isMobileApp,
                    ctaText = ctaText,
                    ctaLink = data.ctaLink,
                )
            } else {
                null
            },
            slateActionFallbackLabel = if (hasKnownTreatmentJourney) ctaText else null,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                    sessionData = context.sessionData,
                    setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
                ),
                includeBrandInfo = false,
            ),
        )
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: BrandBestsellersUpdatedData,
        allRecommenderData: List<RecommenderData>,
    ): BrandBestsellersUpdatedData? {
        val retained = layoutPlanProvider.get(context, allRecommenderData)
            .retainedRecoveryKeys(MiniShopSlot.JOURNEY, context, ownData) ?: return null
        return ownData.copy(recoveryKeys = retained)
    }

    private fun componentContainerStyle(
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
}

internal data class BrandBestsellersUpdatedData(
    override val buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    override val recommenderClassName: String,
    override val recoveryKeys: List<ProductForEnrichment>,
    val ctaLink: String,
    override val showVerticalImagery: Boolean? = null,
) : MiniShopJourneyData {
    override val type: ComponentType = ComponentType.PRODUCT_TILE_CAROUSEL
    override val identifier: String? = null
    override val onClickEventName: String = MINI_BRAND_BESTSELLERS_CAROUSEL
}
