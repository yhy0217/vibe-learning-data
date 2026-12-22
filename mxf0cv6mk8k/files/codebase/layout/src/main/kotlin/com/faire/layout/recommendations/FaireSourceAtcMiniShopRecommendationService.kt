package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_ATC_MINI_SHOP_MAX_RECOMMENDATIONS
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_ATC_MINI_SHOP_RETRIEVAL_OVER_FETCH_MULTIPLIER
import com.faire.layout.OnClickEventNames.ATC_MINI_SHOP_FAIRE_SOURCE_PRODUCT_GRID
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.GetFaireSourceAtcMiniShopRequest
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchRecommendedProductsClient
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shared data fetching for the Faire Source ATC mini shop product grid.
 */
@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
class FaireSourceAtcMiniShopRecommendationService @Inject internal constructor(
    private val activeCartedProductTokensFetcher: ActiveCartedProductTokensFetcher,
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
) {
    data class Grid(
        val rpcProducts: List<RpcProduct>,
        val onClickEventName: String,
        val loggingData: ComponentLoggingData,
    )

    fun resolveGrid(
        request: GetFaireSourceAtcMiniShopRequest,
        retailerToken: Token<RETAILER>,
        requestId: String,
    ): Grid? {
        val productTokens = request.productTokens
        if (productTokens.isEmpty()) {
            return null
        }

        val maxRecommendations = settings.get(FAIRE_SOURCE_ATC_MINI_SHOP_MAX_RECOMMENDATIONS).toInt()
        val overFetchMultiplier = settings.get(FAIRE_SOURCE_ATC_MINI_SHOP_RETRIEVAL_OVER_FETCH_MULTIPLIER).toInt()

        val productContainerDefinition = ProductContainerDefinition(
            productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_ATC_MINI_SHOP_PRODUCT_GRID,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
        )
        val rpcProducts = fetchAnchoredRecommendations(
            retailerToken = retailerToken,
            surface = FaireSourceSurface.FAIRE_SOURCE_ATC_MINI_SHOP,
            anchorProductTokens = productTokens,
            requestId = requestId,
            maxNumResults = maxRecommendations * overFetchMultiplier,
            productContainerDefinition = productContainerDefinition,
        ).take(maxRecommendations)
        if (rpcProducts.isEmpty()) {
            return null
        }

        val platformId = actionScopedRequestInformation.getIfInScope()?.platformId ?: "unknown"
        val componentName = "$platformId$ATC_MINI_SHOP_FAIRE_SOURCE_PRODUCT_GRID"
        val componentContainerDefinition = ComponentContainerDefinition(
            productContainerDefinition = productContainerDefinition,
        )

        return Grid(
            rpcProducts = rpcProducts,
            onClickEventName = componentName,
            loggingData = ComponentLoggingData(
                requestId = requestId,
                componentContainerDefinition = componentContainerDefinition,
            ),
        )
    }

    /**
     * Faire Source recommendations for [surface] anchored on [anchorProductTokens], excluding carted
     * and anchor products. Empty if search fails.
     */
    fun fetchAnchoredRecommendations(
        retailerToken: Token<RETAILER>,
        surface: FaireSourceSurface,
        anchorProductTokens: List<String>,
        requestId: String,
        maxNumResults: Int,
        productContainerDefinition: ProductContainerDefinition,
    ): List<RpcProduct> {
        val cartedProductTokens = activeCartedProductTokensFetcher
            .getNonCheckedOutProductTokens(retailerToken)
            .map { it.id }

        val response = try {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = retailerToken.id,
                surface = surface,
                anchorProductTokens = anchorProductTokens,
                requestId = requestId,
                maxNumResults = maxNumResults,
                excludedProductTokens = (cartedProductTokens + anchorProductTokens).toSet(),
                productContainerDefinition = productContainerDefinition,
            )
        } catch (_: Exception) {
            return listOf()
        }

        return response.rpcProducts.filter { it.token != null }
    }
}
