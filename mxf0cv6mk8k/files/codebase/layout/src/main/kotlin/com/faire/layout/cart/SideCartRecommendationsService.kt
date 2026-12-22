package com.faire.layout.cart

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.CartRecommendationSetting.CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT
import com.faire.layout.CartRecommendationSetting.SIDE_CART_RECOMMENDATIONS_MAX_PRODUCTS
import com.faire.layout.CartRecommendationSetting.SIDE_CART_RECOMMENDATIONS_MIN_PRODUCTS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.Resolved
import com.faire.layout.product_tiles.presentation.LegacyProductTileConverter
import com.faire.layout_compiler.ComponentDisplayPage.CART_PAGE
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SIDE_CART_261118
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Tile
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig.EVALUATE
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TILE_CANDIDATE_MULTIPLIER = 2

/**
 * Builds the "Complete your cart" carousel for the session's active cart, recommending products
 * from the brand being viewed. Returns an empty response when too few tiles resolve to show it.
 */
@Singleton
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class SideCartRecommendationsService @Inject constructor(
    private val cartRecommendationResolver: CartRecommendationResolver,
    private val layoutRetailerProvider: ActionScopedOptional<LayoutRetailer>,
    private val layoutRpcLeanProductTileAdapter: LayoutRpcLeanProductTileAdapter,
    private val impressionsRecorder: ImpressionsRecorder,
    private val stringTranslator: StringTranslator,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val legacyProductTileConverter: LegacyProductTileConverter,
) {
    fun getSideCartRecommendations(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        productSurfaceContainer: ProductSurfaceContainer?,
        productContainerVariant: ProductContainerVariant?,
    ): SideCartRecommendationsResponse {
        val cartToken = layoutRetailerProvider.getIfInScope()?.activeCartToken?.toToken<CART>()
            ?: return SideCartRecommendationsResponse()

        val requestId = impressionsRecorder.generateImpressionId()

        val maxProductsToTake = settings.get(SIDE_CART_RECOMMENDATIONS_MAX_PRODUCTS)

        val recommendations = cartRecommendationResolver.resolve(
            retailerToken = retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            requestId = requestId,
            maxNumResults = settings.get(CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT),
        )
        if (recommendations !is Resolved) return SideCartRecommendationsResponse()

        val products = recommendations.recommendedProducts
            .take(maxProductsToTake * TILE_CANDIDATE_MULTIPLIER)
            .map { ProductForEnrichment.fromProto(it) }

        val tilesWithBrands = layoutRpcLeanProductTileAdapter.toLeanProductTiles(
            products = products,
            renderingConfig = EVALUATE,
            displayPage = CART_PAGE,
        )

        val resolvedTiles = tilesWithBrands.products[EVALUATE].orEmpty()
        if (resolvedTiles.size < settings.get(SIDE_CART_RECOMMENDATIONS_MIN_PRODUCTS)) {
            return SideCartRecommendationsResponse()
        }
        val takenTiles = resolvedTiles.take(maxProductsToTake)
        val firstTile = takenTiles.first()
        val productTiles = listOf(
            firstTile.copy(
                settingsToAssignOnView = (firstTile.settingsToAssignOnView + recommendations.settingsToAssignOnView)
                    .distinct(),
            ),
        ) + takenTiles.drop(1)

        recordImpressions(
            path = "/api/recommendations/side_cart/$cartToken/brand/$brandToken",
            requestId = requestId,
            tiles = productTiles,
            productSurfaceContainer = productSurfaceContainer,
            productContainerVariant = productContainerVariant,
        )

        val showVerticalImagery = shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken)
        val renderableProductTiles = legacyProductTileConverter.convertOrNull(
            tiles = productTiles,
            retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()),
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_SIDE_CART_261118,
            variant = Tile.ProductTileVariant.EVALUATE_TILE,
            showVerticalImagery = showVerticalImagery,
        ).orEmpty()

        return SideCartRecommendationsResponse(
            requestId = requestId,
            title = stringTranslator.get("layout.cart.side_cart_recommendations.title"),
            productTiles = if (renderableProductTiles.isEmpty()) productTiles else listOf(),
            renderableProductTiles = renderableProductTiles,
            showVerticalImagery = showVerticalImagery,
        )
    }

    private fun recordImpressions(
        path: String,
        requestId: String,
        tiles: List<LeanProductTile>,
        productSurfaceContainer: ProductSurfaceContainer?,
        productContainerVariant: ProductContainerVariant?,
    ) {
        val impressionRequest = impressionsRecorder.storeImpressionRequest(
            request = null,
            path = path,
            requestId = requestId,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = productSurfaceContainer,
                    productContainerVariant = productContainerVariant,
                ),
            ),
        )
        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = impressionRequest,
            containerName = "brand_side_cart_product_recommendations",
            tiles = tiles,
            brandsByToken = mapOf(),
            productSurfaceContainer = productSurfaceContainer,
            productContainerVariant = productContainerVariant,
        )
    }
}
