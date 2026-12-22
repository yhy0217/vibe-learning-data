package com.faire.layout.post_atc_toast

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.common.toTokenOrNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.CartRecommendationSetting.CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT
import com.faire.layout.CartRecommendationSetting.POST_ATC_TOAST_SHOW_MSRP_261007
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.OnClickEventNames.POST_ATC_TOAST_COMPLETE_YOUR_CART_PRODUCT_GRID
import com.faire.layout.ProductForEnrichment
import com.faire.layout.cart.CartRecommendationResolver
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.Resolved
import com.faire.layout.general_components.toAssignSettingActions
import com.faire.layout.product_tiles.policy.applyEvaluateOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.recommendations.FaireSourceAtcMiniShopRecommendationService
import com.faire.layout.recommendations.sdui.RecommenderProductGridBuilder
import com.faire.layout.recommendations.sdui.RecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIGridComponentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.GetPostAtcToastRequest
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileProductInfoSection
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_TILE_COUNT = 3
private const val MIN_TILE_COUNT = 1

private const val SURVIVORSHIP_WINDOW = MAX_TILE_COUNT * 2

/**
 * Post-ATC toast recommendations: same-brand via [CartRecommendationResolver], or cross-brand for
 * Faire Source brands anchored on the products just added.
 */
@Singleton
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class PostAtcToastCompleteYourCartSduiProducerRecommender @Inject constructor(
    private val settings: Settings,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val titleResolver: PostAtcToastTitleResolver,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val cartRecommendationResolver: CartRecommendationResolver,
    private val faireSourceRecommendationService: FaireSourceAtcMiniShopRecommendationService,
    private val productGridBuilder: RecommenderProductGridBuilder,
    private val tileResolver: RecommenderProductTileResolver,
    private val renderableProductTileAdaptor: LoggedInRenderableProductTileAdaptor,
) : ComponentProducerRecommender<PostAtcToastCompleteYourCartSduiData>() {

    // No maxTileOverride: convert() caps keys after enrichment so a later candidate can backfill.
    override val config = RecommenderConfig(
        minTileOverride = MIN_TILE_COUNT,
        productTilePolicy = productTilePolicy { applyEvaluateOverlay() },
    )

    private val tileRendering = ProductTileRenderingSpec(
        renderableTileAdaptor = renderableProductTileAdaptor,
        showFavouriteOnlyWhenFavourited = true,
        showFindSimilarCta = false,
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val retailerToken = context.retailerTokenOptional ?: return@produced null
            val brandToken = PostAtcToastLayoutCompiler.parseBrandToken(context.identifier) ?: return@produced null
            val cartToken = context.retailer?.activeCartToken?.toToken<CART>() ?: return@produced null
            val requestId = context.requestId ?: return@produced null

            val request = context.typedRequest<GetPostAtcToastRequest>()
            val justAddedProductTokens = request
                ?.productTokens
                .orEmpty()
                .mapNotNull { it.toTokenOrNull<PRODUCT>() }
            val maxNumResults = settings.get(CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT)

            val data = if (isFaireSourceToast(retailerToken, brandToken)) {
                resolveFaireSource(
                    retailerToken = retailerToken,
                    justAddedProductTokens = justAddedProductTokens,
                    isBelowFaireSourceMinimum = request?.isFaireSourceMinimumReached == false,
                    requestId = requestId,
                    maxNumResults = maxNumResults,
                )
            } else {
                resolveSameBrand(
                    retailerToken = retailerToken,
                    brandToken = brandToken,
                    cartToken = cartToken,
                    justAddedProductTokens = justAddedProductTokens,
                    requestId = requestId,
                    maxNumResults = maxNumResults,
                )
            } ?: return@produced null
            data.takeIf { it.recoveryKeys.size >= MIN_TILE_COUNT }
        }
    }

    private fun resolveFaireSource(
        retailerToken: Token<RETAILER>,
        justAddedProductTokens: List<Token<PRODUCT>>,
        isBelowFaireSourceMinimum: Boolean,
        requestId: String,
        maxNumResults: Int,
    ): PostAtcToastCompleteYourCartSduiData? {
        if (justAddedProductTokens.isEmpty()) return null

        return PostAtcToastCompleteYourCartSduiData(
            onClickEventName = POST_ATC_TOAST_COMPLETE_YOUR_CART_PRODUCT_GRID,
            recoveryKeys = faireSourceRecommendationService.fetchAnchoredRecommendations(
                retailerToken = retailerToken,
                surface = FaireSourceSurface.FAIRE_SOURCE_POST_ATC_TOAST,
                anchorProductTokens = justAddedProductTokens.map { it.id },
                requestId = requestId,
                maxNumResults = maxNumResults,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.POST_ADD_TO_CART_TOAST_COMPLETE_YOUR_CART_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ).map { ProductForEnrichment.fromProto(it) },
            section = if (isBelowFaireSourceMinimum) {
                PostAtcToastRecommendationSection.FAIRE_SOURCE_UNDER_MINIMUM
            } else {
                PostAtcToastRecommendationSection.FAIRE_SOURCE
            },
        )
    }

    private fun resolveSameBrand(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        cartToken: Token<CART>,
        justAddedProductTokens: List<Token<PRODUCT>>,
        requestId: String,
        maxNumResults: Int,
    ): PostAtcToastCompleteYourCartSduiData? {
        val resolved = cartRecommendationResolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = requestId,
            maxNumResults = maxNumResults,
            justAddedProductTokens = justAddedProductTokens,
        ) as? Resolved ?: return null
        return PostAtcToastCompleteYourCartSduiData(
            onClickEventName = POST_ATC_TOAST_COMPLETE_YOUR_CART_PRODUCT_GRID,
            recoveryKeys = resolved.recommendedProducts.map { ProductForEnrichment.fromProto(it) },
            settingsToAssignOnView = resolved.settingsToAssignOnView,
        )
    }

    private fun isFaireSourceToast(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): Boolean = faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(
        fulfilledByFaireStatus = layoutEntitiesProvider.getLayoutBrand(brandToken).fulfilledByFaireStatus
            ?: FulfilledByFaireStatusType.NOT_ENROLLED,
        retailerToken = retailerToken,
    )

    override fun convert(
        context: LayoutCompilerContext,
        data: PostAtcToastCompleteYourCartSduiData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()

        val effectiveKeys = context.getEffectiveRecoveryKeys(data)
        val recovered = batch.recoverProductTiles(effectiveKeys)
        val recoveredKeys = effectiveKeys.filter { recovered.containsKey(it) }

        // Tiles can also drop while being built, so keep only keys the grid builder's resolver keeps.
        val windowKeys = recoveredKeys.take(SURVIVORSHIP_WINDOW)
        val builtTokens = tileResolver.resolveProductTiles(
            context = context,
            data = withKeys(context, data, windowKeys),
            batch = batch,
            variant = ProductTileVariant.CONDENSED,
            tileRendering = tileRendering,
        ).mapNotNullToSet { it.productToken() }
        val renderKeys = windowKeys.filter { it.token.id in builtTokens }.take(MAX_TILE_COUNT)
        if (renderKeys.size < MIN_TILE_COUNT) return listOf()

        val renderData = withKeys(context, data, renderKeys)
        val brandsByProductToken = renderKeys
            .takeIf { data.section != PostAtcToastRecommendationSection.SAME_BRAND }
            .orEmpty()
            .mapNotNull { key -> recovered[key]?.brand?.let { key.token.id to it } }
            .toMap()
        val showMsrp = context.retailerTokenOptional
            ?.let { settings.get(it, POST_ATC_TOAST_SHOW_MSRP_261007) } ?: false

        return productGridBuilder.buildStandardProductGrid(
            context = context,
            data = renderData,
            batch = batch,
            title = titleResolver.title(data.section),
            titleType = PostAtcToastTitleResolver.TITLE_TYPE,
            titleDecorators = PostAtcToastTitleResolver.TITLE_DECORATORS,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter
                .getProductComponentContainerData(componentName),
            variant = ProductTileVariant.CONDENSED,
            onView = data.settingsToAssignOnView.toSet().toAssignSettingActions(),
            tileRendering = tileRendering,
            columnSpacingOverride = Spacing.S,
            // Keep three columns for partial rows so tiles don't stretch.
            columnLayoutOverride = SDUIGridComponentFactory.ColumnLayoutSpec.Responsive(
                responsiveNumColumns = ResponsiveInt(
                    mobileAndAbove = MAX_TILE_COUNT,
                    tabletAndAbove = MAX_TILE_COUNT,
                    desktopAndAbove = MAX_TILE_COUNT,
                    xLargeAndAbove = MAX_TILE_COUNT,
                ),
            ),
        ).map { component ->
            val grid = component.gridComponent ?: return@map component
            component.copy(
                gridComponent = grid.copy(
                    tiles = grid.tiles.map { it.withToastContent(brandsByProductToken, showMsrp) },
                ),
            )
        }
    }

    private fun withKeys(
        context: LayoutCompilerContext,
        data: PostAtcToastCompleteYourCartSduiData,
        keys: List<ProductForEnrichment>,
    ): PostAtcToastCompleteYourCartSduiData {
        val copy = data.copy(recoveryKeys = keys)
        context.setModifiedRecoveryKeys(copy, keys)
        return copy
    }

    private fun Tile.productToken(): String? = renderableProductTile?.metadata?.productToken

    private fun Tile.withToastContent(
        brandsByProductToken: Map<String, LeanProductTile.Brand>,
        showMsrp: Boolean,
    ): Tile = copy(
        renderableProductTile = renderableProductTile?.let { tile ->
            tile.copy(
                media = tile.media?.copy(optionsDetails = null),
                productInfo = tile.productInfo?.let { info ->
                    info.copy(
                        name = null,
                        price = if (showMsrp) info.price else info.price?.withoutMsrp(),
                        infoLines = listOf(),
                    )
                },
                badges = null,
                tags = null,
                brandInfo = tile.metadata?.productToken
                    ?.let(brandsByProductToken::get)
                    ?.toCondensedBrandInfo(),
            )
        },
    )

    private fun RenderableProductTileProductInfoSection.Price.withoutMsrp(): RenderableProductTileProductInfoSection.Price =
        copy(display = display?.copy(formattedRetailPrice = null))

    private fun LeanProductTile.Brand.toCondensedBrandInfo(): RenderableProductTileBrandInfoSection? {
        val brandName = name ?: return null
        return RenderableProductTileBrandInfoSection(
            brandToken = token,
            variant = RenderableProductTileBrandInfoSection.ResponsiveVariant(
                mobileAndAbove = RenderableProductTileBrandInfoSection.Variant(
                    condensed = RenderableProductTileBrandInfoSection.Variant.Condensed(
                        name = RenderableProductTileBrandInfoSection.BrandName(brandName = brandName),
                    ),
                ),
            ),
        )
    }
}

enum class PostAtcToastRecommendationSection {
    SAME_BRAND,
    FAIRE_SOURCE,
    FAIRE_SOURCE_UNDER_MINIMUM,
}

data class PostAtcToastCompleteYourCartSduiData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
    val settingsToAssignOnView: List<String> = listOf(),
    val section: PostAtcToastRecommendationSection = PostAtcToastRecommendationSection.SAME_BRAND,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_GRID
    override val showVerticalImagery: Boolean? = null
}
