package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.events.ComponentContainerData
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.MINI_BRAND_COLLECTION
import com.faire.layout.ProductForEnrichment
import com.faire.layout.isMobileClient
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.MINI_SHOP_CAROUSEL_MAX_PRODUCTS
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.MINI_SHOP_CAROUSEL_MIN_PRODUCTS
import com.faire.layout.product_tiles.policy.applyEvaluateOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderCarouselCtaButtonResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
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
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig.EVALUATE
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Emits the product-page mini-shop collection carousel as an SDUI [Component] directly.
 *
 * Shares collection fetching via [ProductPageMiniShopLayoutHelper] and ranks products via
 * [ProductPageMiniShopCollectionProductRanker]. [finalAdjustment] delegates slot selection to
 * [MiniShopLayoutPlanProvider].
 *
 * Also serves the legacy LayoutElement product-page endpoint: [convert] wraps an equivalent
 * [LayoutElement] instead of building the native SDUI component when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint extracts
 * `Component.layoutElement`.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class ProductPageMiniShopCollectionCarouselSduiProducerRecommender @Inject constructor(
    private val productPageMiniShopLayoutHelper: ProductPageMiniShopLayoutHelper,
    private val collectionProductRanker: ProductPageMiniShopCollectionProductRanker,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val stringTranslator: StringTranslator,
    private val carouselCtaButtonResolver: RecommenderCarouselCtaButtonResolver,
    private val settings: Settings,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val layoutPlanProvider: MiniShopLayoutPlanProvider,
) : ComponentProducerRecommender<ProductPageMiniShopCollectionCarouselSduiData>() {

    override val config = RecommenderConfig(
        badgeRenderingConfigOverride = EVALUATE,
        productTilePolicy = productTilePolicy { applyEvaluateOverlay() },
    )

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        buyModeTreatment: BuyModePdpTreatment?,
        bestsellersDecision: MiniShopBestsellersDecision,
    ): RecommenderData? {
        return produced(context) {
            val treatment = buyModeTreatment ?: BuyModePdpTreatment.Ineligible
            if (RetailerSessionData.fromSessionData(context.sessionData) == null) return@produced null

            val productToken = context.identifier?.toToken<PRODUCT>() ?: return@produced null
            val request = context.typedRequest<ProductPageLayoutRequest>() ?: return@produced null
            val brandToken = context.brand?.token?.toToken<BRAND>() ?: return@produced null
            val requestId = context.requestId ?: return@produced null
            val retailerToken = context.retailerTokenOptional ?: return@produced null

            val hasKnownTreatmentJourney = BuyModePdpExperimentPolicy.treatmentJourney(treatment) != null
            if (!hasKnownTreatmentJourney && bestsellersDecision.takesSlot()) return@produced null

            val minimum = if (hasKnownTreatmentJourney) MiniShopProductAllocator.VISIBLE_ROW_SIZE else MINI_SHOP_CAROUSEL_MIN_PRODUCTS

            val collection = productPageMiniShopLayoutHelper.getRelevantCollection(
                referringProductBasedCollectionToken = request.referringProductBasedCollectionToken?.toToken(),
                productToken = productToken,
            ) ?: return@produced null
            if (collection.unfilteredProductTokens.size < minimum) return@produced null

            val rankedAndFilteredTokens = collectionProductRanker.rank(
                sourceProductToken = productToken,
                collectionProductTokens = collection.unfilteredProductTokens,
                retailerToken = retailerToken,
                brandToken = brandToken,
                maxProducts = MINI_SHOP_CAROUSEL_MAX_PRODUCTS,
                minProducts = minimum,
                requestId = requestId,
                sourceName = "more_from_brand.collection_carousel",
            )

            val showVerticalImagery = shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken)

            ProductPageMiniShopCollectionCarouselSduiData(
                buyModeTreatment = treatment,
                recommenderClassName = getRecommenderClassName(),
                recoveryKeys = rankedAndFilteredTokens.map { ProductForEnrichment(token = it) },
                collectionToken = collection.token,
                collectionName = collection.name,
                showVerticalImagery = if (showVerticalImagery) true else null,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ProductPageMiniShopCollectionCarouselSduiData,
        batch: TileBatch,
    ): List<Component> {
        val collectionToken = data.collectionToken
        val collectionName = data.collectionName
        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val productToken = context.identifier?.toToken<PRODUCT>()
        val ctaLink = urlFactoryBuilderProvider
            .get()
            .build(viewOnTheWeb = true)
            .productBasedCollectionPage(collectionToken)
            .toString()
        val ctaText = if (context.requestInformation.isMobileApp) {
            null
        } else {
            stringTranslator.get("layout.mini_brand_shop.collection_carousel.cta_text")
        }
        val mainText = stringTranslator.get(
            "layout.mini_brand_shop.collection_carousel.main_text",
            collectionName,
        )
        if (context.convertToLegacyLayoutElementComponents) {
            val components = listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = mainText,
                        placement = null,
                        type = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
                        loggingData = ComponentLoggingData(
                            componentContainerDefinition = ComponentContainerDefinition(
                                productContainerDefinition = ProductContainerDefinition(
                                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL,
                                    productContainerVariant = ProductContainerVariant.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_COLLECTION,
                                ),
                            ),
                        ),
                        onClickEventName = MINI_BRAND_COLLECTION,
                        retailerIdentifier = context.retailerTokenOptional?.id,
                        ctaText = ctaText,
                        ctaLink = ctaLink,
                    ).copy(
                        impressionPathOverride = productToken?.let {
                            "/api/product/$it/collection-carousel/${collectionToken.id}"
                        },
                        showVerticalImagery = null,
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
            return BuyModePdpExperimentPolicy.withExposure(components, data.buyModeTreatment)
        }
        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = mainText,
            componentName = MINI_BRAND_COLLECTION,
            onView = BuyModePdpExperimentPolicy.onView(data.buyModeTreatment),
            componentContainerData = ComponentContainerData.forProduct(
                productSurfaceContainer = ProductSurfaceContainer.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL,
                productContainerVariant = ProductContainerVariant.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_COLLECTION,
            ),
            variant = ProductTileVariant.EVALUATE_TILE,
            carouselStyle = carouselStyle(isMobileApp, isPdpRedesignEnabled(context)),
            componentContainerStyle = componentContainerStyle(isMobileApp),
            legacyCtaButton = carouselCtaButtonResolver.resolve(
                isMobile = context.requestInformation.isMobileClient,
                ctaText = ctaText,
                ctaLink = ctaLink,
            ),
            slateActionFallbackLabel = stringTranslator.get("layout.server_driven_ui.shop_all"),
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                    sessionData = context.sessionData,
                    setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
                ),
                includeBrandInfo = false,
            ),
            impressionPath = productToken?.let { "/api/product/$it/collection-carousel/${collectionToken.id}" },
        )
    }

    private fun isPdpRedesignEnabled(context: LayoutCompilerContext): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return false
        return PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled(settings, retailerSessionData)
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: ProductPageMiniShopCollectionCarouselSduiData,
        allRecommenderData: List<RecommenderData>,
    ): ProductPageMiniShopCollectionCarouselSduiData? {
        val retained = layoutPlanProvider.get(context, allRecommenderData)
            .retainedRecoveryKeys(MiniShopSlot.COLLECTION, context, ownData) ?: return null
        return ownData.copy(recoveryKeys = retained)
    }

    /**
     * Carousel chrome matching the legacy
     * [com.faire.layout.server_driven_ui_converters.components.SDUICarouselComponentConverter] for a
     * product-token carousel on the product page: default primary nav control + default loop, no
     * tile spacing, and the standard product tile widths with the product-page web `xLargeAndAbove`
     * removed unless [isPdpRedesignEnabled] restores it, matching [ProductPageLayoutCompiler]'s
     * equivalent carousel bump for the wider 1920px redesign section.
     */
    private fun carouselStyle(isMobileApp: Boolean, isPdpRedesignEnabled: Boolean): SDUICarouselComponentFactory.StyleSpec =
        ProductPageCarouselStyleResolver.carouselStyle(isMobileApp, isPdpRedesignEnabled).copy(
            tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Unset,
        )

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

internal data class ProductPageMiniShopCollectionCarouselSduiData(
    override val buyModeTreatment: BuyModePdpTreatment = BuyModePdpTreatment.Ineligible,
    override val recommenderClassName: String,
    override val recoveryKeys: List<ProductForEnrichment>,
    val collectionToken: Token<PRODUCT_BASED_COLLECTION>,
    val collectionName: String,
    override val showVerticalImagery: Boolean?,
) : MiniShopRecommenderData, RecommenderDataWithProductTiles {
    override val type: ComponentType = ComponentType.HIGHLIGHTED_PRODUCTS_CAROUSEL
    override val identifier: String? = null
    override val onClickEventName: String? = MINI_BRAND_COLLECTION
}
