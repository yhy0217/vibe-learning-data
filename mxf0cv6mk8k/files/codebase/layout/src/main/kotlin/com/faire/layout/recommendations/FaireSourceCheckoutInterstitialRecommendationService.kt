package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_ANCHOR_PRODUCTS
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_RECOMMENDATIONS
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_RETRIEVAL_OVER_FETCH_MULTIPLIER
import com.faire.layout.OnClickEventNames.CHECKOUT_INTERSTITIAL_FAIRE_SOURCE_PRODUCT_GRID
import com.faire.layout.faire_source_checkout_interstitial.metrics.FaireSourceCheckoutInterstitialOutcomeMetric
import com.faire.layout.faire_source_checkout_interstitial.metrics.FaireSourceCheckoutInterstitialOutcomeMetric.Labels.OUTCOME
import com.faire.layout.faire_source_checkout_interstitial.metrics.FaireSourceCheckoutInterstitialOutcomeMetric.Outcome
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.brands.BrandsInActiveCartFetcher
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.FAIRE_SOURCE))

/**
 * Shared data fetching for the Faire Source checkout interstitial product grid.
 *
 * The interstitial shows after "proceed to checkout" and before the order is submitted, so the
 * products being checked out are still non-checked-out carted products. The most recently carted
 * of them, up to [FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_ANCHOR_PRODUCTS], anchor the search
 * request, and every one of them is excluded from the results.
 */
@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
class FaireSourceCheckoutInterstitialRecommendationService @Inject internal constructor(
    private val activeCartedProductTokensFetcher: ActiveCartedProductTokensFetcher,
    private val brandsInActiveCartFetcher: BrandsInActiveCartFetcher,
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
) {
    data class Grid(
        val rpcProducts: List<RpcProduct>,
        val onClickEventName: String,
    )

    fun resolveGrid(
        retailerToken: Token<RETAILER>,
        requestId: String,
        checkoutBrandToken: Token<BRAND>?,
        productContainerDefinition: ProductContainerDefinition?,
    ): Grid? {
        val cartedProductTokens = activeCartedProductTokensFetcher
            .getNonCheckedOutProductTokens(retailerToken)
            .map { it.id }
        if (cartedProductTokens.isEmpty()) {
            recordOutcome(Outcome.NO_CARTED_PRODUCTS)
            return null
        }

        val maxRecommendations = settings.get(FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_RECOMMENDATIONS).toInt()
        val overFetchMultiplier = settings.get(FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_RETRIEVAL_OVER_FETCH_MULTIPLIER).toInt()
        val maxAnchorProducts = settings.get(FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_ANCHOR_PRODUCTS).toInt()
        val platformId = actionScopedRequestInformation.getIfInScope()?.platformId ?: "unknown"
        val onClickEventName = "$platformId$CHECKOUT_INTERSTITIAL_FAIRE_SOURCE_PRODUCT_GRID"

        val response = try {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = retailerToken.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL,
                anchorProductTokens = cartedProductTokens.take(maxAnchorProducts),
                requestId = requestId,
                maxNumResults = maxRecommendations * overFetchMultiplier,
                excludedProductTokens = cartedProductTokens.toSet(),
                excludedBrandTokens = resolveExcludedBrandTokens(retailerToken, checkoutBrandToken),
                productContainerDefinition = productContainerDefinition,
            )
        } catch (e: Exception) {
            slowLogger.warn(
                key = "faire-source-checkout-interstitial-search-failed",
                throwable = e,
                messageSupplier = { "Faire Source checkout interstitial search failed, returning no grid" },
                metadataSupplier = {
                    CustomLogDetails.metadata(
                        "retailerToken" to retailerToken.id,
                        "requestId" to requestId,
                    )
                },
            )
            recordOutcome(Outcome.RETRIEVAL_ERROR)
            return null
        }

        val rpcProducts = response.rpcProducts
            .filter { it.token != null }
            .take(maxRecommendations)
        if (rpcProducts.isEmpty()) {
            recordOutcome(Outcome.EMPTY_RPC_RESPONSE)
            return null
        }

        recordOutcome(Outcome.RESOLVED)
        return Grid(
            rpcProducts = rpcProducts,
            onClickEventName = onClickEventName,
        )
    }

    private fun resolveExcludedBrandTokens(
        retailerToken: Token<RETAILER>,
        checkoutBrandToken: Token<BRAND>?,
    ): Set<String> {
        if (checkoutBrandToken == null) return setOf()
        return brandsInActiveCartFetcher.getBrandTokens(retailerToken)
            .filterNot { it == checkoutBrandToken }
            .mapTo(mutableSetOf()) { it.id }
    }

    private fun recordOutcome(outcome: Outcome) {
        FaireSourceCheckoutInterstitialOutcomeMetric.increment(OUTCOME withValue outcome)
    }
}
