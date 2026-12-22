package com.faire.layout.cart

import com.faire.common.TokenType.CART
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_ENABLED_260407
import com.faire.layout.CartRecommendationSetting.CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT
import com.faire.layout.CartRecommendationSetting.FULL_CART_RECOMMENDATIONS_MAX_PRODUCTS
import com.faire.layout.CartRecommendationSetting.FULL_CART_RECOMMENDATIONS_MIN_PRODUCTS
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames.CHECKOUT_BRAND_COMPLETE_YOUR_CART_PRODUCTS
import com.faire.layout.OnClickEventNames.CHECKOUT_BRAND_REORDER_PRODUCTS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.cart.CartDetailsCarouselComponents.CART_DETAILS_PRODUCT_CAROUSEL_CONTAINER_STYLE
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.EmptyCart
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.NoRecommendations
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.Resolved
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.RetrievalError
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Labels.OUTCOME
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.BELOW_MIN_TILES
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.EMPTY_CART_READ
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.EMPTY_RPC_RESPONSE
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.REORDER_FILTER_BELOW_MIN
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.RETRIEVAL_ERROR
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.SHOWN
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.TILE_RESOLUTION_FAILED
import com.faire.layout.general_components.toAssignSettingActions
import com.faire.layout.product_tiles.policy.applyEvaluateOverlay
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
import com.faire.layout_compiler.RecommenderDataWithProducts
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
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART_RECOMMENDATIONS)

/**
 * Recommends complementary products from the brand already in the retailer's cart, on the cart details
 * page.
 */
@Singleton
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
class CartDetailsPageCompleteYourCartSduiProducerRecommender @Inject internal constructor(
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val cartRecommendationResolver: CartRecommendationResolver,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : ComponentProducerRecommender<CartDetailsPageCompleteYourCartSduiData>() {

    // 0 disables the framework's tile floor outright, which convert() replaces with the real minimum
    // against resolved tiles. Any value above zero drops the data before convert() runs: 5
    // (LAYOUT_ELEMENT_DATA_MIN_LIMIT in production) would lose the control spacer on 4-recommendation
    // requests, and 1 would still lose requests whose candidates are all content-filtered, leaving them
    // with no recorded outcome.
    override val config = RecommenderConfig(
        minTileOverride = 0,
        productTilePolicy = productTilePolicy { applyEvaluateOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            RetailerSessionData.fromSessionData(context.sessionData) ?: return@produced null

            val retailerToken = context.retailerTokenOptional ?: return@produced null
            val brandToken = CartDetailsLayoutCompiler.parseBrandToken(context.identifier) ?: return@produced null
            val cartToken = context.retailer?.activeCartToken?.toToken<CART>() ?: return@produced null
            val requestId = context.requestId ?: return@produced null

            val recommendations = cartRecommendationResolver.resolve(
                retailerToken = retailerToken,
                brandToken = brandToken,
                cartToken = cartToken,
                requestId = requestId,
                maxNumResults = settings.get(CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT),
            )
            val resolved = when (recommendations) {
                is Resolved -> recommendations
                is NoRecommendations -> {
                    recordOutcome(context, EMPTY_RPC_RESPONSE)
                    return@produced null
                }
                EmptyCart -> {
                    recordOutcome(context, EMPTY_CART_READ)
                    return@produced null
                }
                RetrievalError -> {
                    recordOutcome(context, RETRIEVAL_ERROR)
                    return@produced null
                }
            }

            CartDetailsPageCompleteYourCartSduiData(
                onClickEventName = CHECKOUT_BRAND_COMPLETE_YOUR_CART_PRODUCTS,
                recoveryKeys = resolved.recommendedProducts.map { ProductForEnrichment.fromProto(it) },
                brandPagePath = urlFactoryBuilderProvider.get()
                    .build(viewOnTheWeb = true)
                    .brandPage(brandToken)
                    .getRelative(),
                settingsToAssignOnView = resolved.settingsToAssignOnView,
                showVerticalImagery = shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken),
            )
        }
    }

    /**
     * Excludes products the reorder carousel is already rendering, reading both key lists via
     * [LayoutCompilerContext.getEffectiveRecoveryKeys] since content filtering and the max-tile limit have
     * already replaced the data objects' own `recoveryKeys`. Unlike the monolith, which excludes everything
     * *eligible* for reorder, this excludes only what reorder renders — so it can clear
     * [FULL_CART_RECOMMENDATIONS_MIN_PRODUCTS] where the monolith would have hidden the carousel.
     */
    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: CartDetailsPageCompleteYourCartSduiData,
        allRecommenderData: List<RecommenderData>,
    ): CartDetailsPageCompleteYourCartSduiData? {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return ownData
        if (!settings.get(retailerSessionData, CART_PAGE_REORDER_CAROUSEL_ENABLED_260407)) return ownData

        val reorderTokens = allRecommenderData
            .filter { it.onClickEventName == CHECKOUT_BRAND_REORDER_PRODUCTS }
            .flatMap { reorderData ->
                when (reorderData) {
                    is RecommenderDataWithProducts -> reorderData.effectiveProducts(context).map { it.token }
                    else -> listOf()
                }
            }
            .toSet()
        if (reorderTokens.isEmpty()) return ownData

        val filteredKeys = context.getEffectiveRecoveryKeys(ownData).filterNot { it.token in reorderTokens }
        if (filteredKeys.size < settings.get(FULL_CART_RECOMMENDATIONS_MIN_PRODUCTS)) {
            recordOutcome(context, REORDER_FILTER_BELOW_MIN)
            return null
        }

        return ownData.copy(recoveryKeys = filteredKeys)
    }

    /**
     * Applies the real minimum against resolved tiles before rendering.
     */
    override fun convert(
        context: LayoutCompilerContext,
        data: CartDetailsPageCompleteYourCartSduiData,
        batch: TileBatch,
    ): List<Component> {
        val effectiveKeys = context.getEffectiveRecoveryKeys(data)
        val resolvedTiles = batch.recoverProductTiles(effectiveKeys)
        val resolvedKeys = effectiveKeys.filter { resolvedTiles.containsKey(it) }
        if (resolvedKeys.size < settings.get(FULL_CART_RECOMMENDATIONS_MIN_PRODUCTS)) {
            recordOutcome(context, if (resolvedKeys.isEmpty()) TILE_RESOLUTION_FAILED else BELOW_MIN_TILES)
            return listOf()
        }
        recordOutcome(context, SHOWN)

        val cappedKeys = resolvedKeys.take(settings.get(FULL_CART_RECOMMENDATIONS_MAX_PRODUCTS))
        val renderData = data.copy(recoveryKeys = cappedKeys)
        context.setModifiedRecoveryKeys(renderData, cappedKeys)

        val componentName = data.onClickEventName!!
        val ctaButton = SDUIButton(
            button = ButtonUIElement(
                label = stringTranslator.get("layout.cart.full_cart_recommendations.cta"),
                variant = ButtonUIElement.ButtonVariant.PLAIN,
            ),
            onClick = listOf(Action(navigate = NavigateAction(link = data.brandPagePath))),
        )
        val onView = data.settingsToAssignOnView.toSet().toAssignSettingActions()

        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = renderData,
            batch = batch,
            title = stringTranslator.get("layout.cart.full_cart_recommendations.title"),
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            variant = ProductTileVariant.EVALUATE_TILE,
            carouselStyle = RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.copy(
                loopBehavior = NO_LOOP,
            ),
            componentContainerStyle = CART_DETAILS_PRODUCT_CAROUSEL_CONTAINER_STYLE,
            ctaButton = ctaButton,
            onView = onView,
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

    /** Join keys for comparing this against the monolith before ramping. Drop once ramped; keep the metric. */
    private fun recordOutcome(context: LayoutCompilerContext, outcome: Outcome) {
        CompleteYourCartOutcomeMetric.increment(OUTCOME withValue outcome)
        val details = buildMap<String, Any> {
            put("outcome", outcome)
            CartDetailsLayoutCompiler.parseBrandToken(context.identifier)?.let { put("brandToken", it) }
            context.retailer?.activeCartToken?.toToken<CART>()?.let { put("cartToken", it) }
            context.requestId?.let { put("requestId", it) }
            put("isEmployeeImpersonating", context.sessionData.isEmployeeImpersonating)
        }
        logger.info(message = SHADOW_PARITY_MESSAGE, metadata = CustomLogDetails.metadata(details))
    }

    companion object {
        internal const val SHADOW_PARITY_MESSAGE = "Complete-Your-Cart outcome"
    }
}

data class CartDetailsPageCompleteYourCartSduiData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
    val brandPagePath: String,
    val settingsToAssignOnView: List<String> = listOf(),
    override val showVerticalImagery: Boolean?,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
}
