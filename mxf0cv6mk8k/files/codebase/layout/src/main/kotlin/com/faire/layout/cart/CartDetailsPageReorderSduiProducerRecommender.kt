package com.faire.layout.cart

import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_ENABLED_260407
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames.CART_PAGE_REORDER_PRODUCTS_ASSIGNMENT
import com.faire.layout.OnClickEventNames.CHECKOUT_BRAND_REORDER_PRODUCTS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.cart.CartDetailsCarouselComponents.CART_DETAILS_PRODUCT_CAROUSEL_CONTAINER_STYLE
import com.faire.layout.general_components.toAssignSettingActions
import com.faire.layout.product_tiles.policy.applyEvaluateOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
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
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.CarouselStyle.LoopBehavior.NO_LOOP
import com.faire.proto.data.Component
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.recommendations.recommenders.product.ranker_applier.InferenceBrandPageProductsRankerApplier
import com.faire.recommendations.recommenders.product.ranker_applier.InferenceBrandPageProductsRankerApplier.InferenceBrandPageProductsRankerApplierData
import com.faire.scope.LegacyRenderingConfig.EVALUATE_PREVIOUS_ORDERED_FOCUS
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CART_PAGE_REORDER_CAROUSEL_MIN_TILES = 2
private const val CART_REORDER_SOURCE = "CART_REORDER"

private val logger = Logger.getLogger(ProductArea.CART_RECOMMENDATIONS)

/**
 * Emits the cart-details reorder carousel as an SDUI [Component] directly, fetching candidates
 * through [CartReorderFetchService].
 */
@Singleton
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
class CartDetailsPageReorderSduiProducerRecommender @Inject internal constructor(
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val cartReorderFetchService: CartReorderFetchService,
    private val rankerApplierFactory: InferenceBrandPageProductsRankerApplier.Factory,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : ComponentProducerRecommender<CartDetailsPageReorderSduiData>() {

    override val config = RecommenderConfig(
        minTileOverride = CART_PAGE_REORDER_CAROUSEL_MIN_TILES,
        badgeRenderingConfigOverride = EVALUATE_PREVIOUS_ORDERED_FOCUS,
        productTilePolicy = productTilePolicy { applyEvaluateOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (RetailerSessionData.fromSessionData(context.sessionData) == null) return@produced null

            val retailerToken = context.retailerTokenOptional ?: return@produced null
            val brandToken = CartDetailsLayoutCompiler.parseBrandToken(context.identifier) ?: return@produced null

            val candidateResult = cartReorderFetchService.fetchPreviouslyOrderedCandidates(
                retailerToken = retailerToken,
                brandToken = brandToken,
            ) ?: return@produced null

            val unrankedTokens = candidateResult.candidateTokens.toList()
            val rankedTokens = context.retailer?.let { retailer ->
                try {
                    rankerApplierFactory.create(
                        audience = RecommenderRetailer.fromLayoutRetailer(retailer),
                        data = InferenceBrandPageProductsRankerApplierData(
                            brandToken = brandToken,
                            requestId = context.requestId ?: return@let null,
                            maxProductsToTake = unrankedTokens.size,
                            sourceName = CART_REORDER_SOURCE,
                        ),
                    ).rank(unrankedTokens, CART_REORDER_SOURCE)
                } catch (e: Exception) {
                    logger.warn(
                        throwable = e,
                        message = "Failed to rank cart reorder candidates via inference, falling back to recency ordering",
                    )
                    null
                }
            }
            val tokensAfterRanking = rankedTokens ?: unrankedTokens
            val filteredIds = cartReorderFetchService.removeProductTokensAlreadyInCart(
                rankedTokenIds = tokensAfterRanking.map { it.id },
                activeCartToken = context.retailer?.activeCartToken?.toToken(),
                brandToken = brandToken,
            ) ?: return@produced null

            CartDetailsPageReorderSduiData(
                onClickEventName = CHECKOUT_BRAND_REORDER_PRODUCTS,
                recoveryKeys = filteredIds.map { ProductForEnrichment(token = it.toToken()) },
                brandPagePath = urlFactoryBuilderProvider.get()
                    .build(viewOnTheWeb = true)
                    .buyItAgain(brandToken)
                    .getRelative(),
                mainText = stringTranslator.get("layout.cart.reorder_carousel.title"),
                ctaText = stringTranslator.get("layout.cart.reorder_carousel.cta"),
                showVerticalImagery = shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken),
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: CartDetailsPageReorderSduiData,
        batch: TileBatch,
    ): List<Component> {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return listOf()
        val isTreatment = settings.get(retailerSessionData, CART_PAGE_REORDER_CAROUSEL_ENABLED_260407)
        if (!isTreatment) {
            return listOf(
                CartDetailsCarouselComponents.buildControlAssignmentSpacer(
                    context = context,
                    settingName = CART_PAGE_REORDER_CAROUSEL_ENABLED_260407.name,
                    assignmentComponentName = CART_PAGE_REORDER_PRODUCTS_ASSIGNMENT,
                ),
            )
        }

        val componentName = data.onClickEventName!!
        val ctaButton = data.brandPagePath?.let { path ->
            SDUIButton(
                button = ButtonUIElement(
                    label = data.ctaText,
                    variant = ButtonUIElement.ButtonVariant.PLAIN,
                ),
                onClick = listOf(
                    Action(navigate = NavigateAction(link = path)),
                ),
            )
        }
        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = data.mainText!!,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            variant = ProductTileVariant.EVALUATE_TILE,
            carouselStyle = RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.copy(
                loopBehavior = NO_LOOP,
            ),
            componentContainerStyle = CART_DETAILS_PRODUCT_CAROUSEL_CONTAINER_STYLE,
            ctaButton = ctaButton,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                    sessionData = context.sessionData,
                    setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
                ),
            ),
        ).map { component ->
            component.copy(
                onView = component.onView +
                    setOf(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407.name).toAssignSettingActions(),
            )
        }
    }
}

data class CartDetailsPageReorderSduiData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
    val brandPagePath: String?,
    val mainText: String? = null,
    val ctaText: String? = null,
    override val showVerticalImagery: Boolean?,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
}
