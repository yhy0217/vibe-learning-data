package com.faire.layout.cart

import com.faire.carts.CartClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.CartRecommendationSetting.GAP_AWARE_CART_RECOMMENDATIONS_ENABLED_260915
import com.faire.layout.CartRecommendationSetting.READ_CART_ANCHORS_FROM_CARTS_ENABLED_261030
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.EmptyCart
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.NoRecommendations
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.Resolved
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations.RetrievalError
import com.faire.layout.persistence.CartItemQueries
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.persistence.Transactor
import com.faire.product_detail_page.producers.TaxonomyTypeTokenResolver.resolveTaxonomyTypeToken
import com.faire.proto.data.RpcProduct
import com.faire.search.SearchRecommendedProductsClient
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART_RECOMMENDATIONS)
private val slowLogger = SlowLogger(logger)

/**
 * Reads the in-cart anchor products and calls the Complete-Your-Cart search RPC, returning the ranked
 * recommendations.
 */
@Singleton
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
class CartRecommendationResolver @Inject internal constructor(
    private val gapAwareLayoutCartRecommendations: GapAwareLayoutCartRecommendations,
    private val settings: Settings,
    private val cartClient: CartClient,
    private val transactor: Transactor,
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    private val wireCache: WireCache,
) {
    sealed interface CartRecommendations {
        val settingsToAssignOnView: List<String> get() = listOf()

        /** Keeps the full [RpcProduct] so `productCandidateId` still joins to search's ranking. */
        data class Resolved(
            val recommendedProducts: List<RpcProduct>,
            override val settingsToAssignOnView: List<String> = listOf(),
        ) : CartRecommendations

        data class NoRecommendations(
            override val settingsToAssignOnView: List<String> = listOf(),
        ) : CartRecommendations

        data object EmptyCart : CartRecommendations

        data object RetrievalError : CartRecommendations
    }

    fun resolve(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        cartToken: Token<CART>,
        requestId: String,
        maxNumResults: Int,
        justAddedProductTokens: List<Token<PRODUCT>> = listOf(),
    ): CartRecommendations {
        return try {
            val replicatedProductTokens by lazy { replicatedCartProductTokens(cartToken, brandToken) }
            val cartProductTokens = if (settings.get(retailerToken, READ_CART_ANCHORS_FROM_CARTS_ENABLED_261030)) {
                cartsProductTokens(cartToken, brandToken) ?: replicatedProductTokens
            } else {
                replicatedProductTokens
            }
            // Just-added products may not be written to the cart yet, so they stand in as anchors for
            // an otherwise empty cart. Search excludes anchors from the results it returns.
            val anchorProductTokens = (justAddedProductTokens + cartProductTokens).distinct()
            if (anchorProductTokens.isEmpty()) return EmptyCart

            val taxonomyTypeTokenByProduct = try {
                wireCache.getProductsByTokens(anchorProductTokens)
                    .mapValues { (_, product) -> product.resolveTaxonomyTypeToken() }
            } catch (e: Exception) {
                logger.warn(throwable = e, message = "Unable to resolve cart anchor taxonomy types")
                mapOf()
            }

            val response = searchRecommendedProductsClient.getBrandCompleteYourCartProducts(
                retailerToken = retailerToken.id,
                brandToken = brandToken.id,
                anchorProductTokens = CartAnchorSelector.orderAnchors(anchorProductTokens, taxonomyTypeTokenByProduct).map { it.id },
                requestId = requestId,
                maxNumResults = maxNumResults,
            )
            if (response.rpcProducts.isEmpty()) {
                return NoRecommendations(settingsToAssignOnView = response.settingsToAssignOnView)
            }

            // Gap-aware ranking reads the remaining brand minimum off Layout's replicated cart. An anchor
            // that has not landed there yet would overstate that gap, so keep search order.
            val recommendedProducts = if (
                settings.get(retailerToken, GAP_AWARE_CART_RECOMMENDATIONS_ENABLED_260915) &&
                replicatedCartContainsAll(cartToken, brandToken, anchorProductTokens) { replicatedProductTokens }
            ) {
                gapAwareLayoutCartRecommendations.rankRpcProducts(
                    rpcProducts = response.rpcProducts,
                    retailerToken = retailerToken,
                    brandToken = brandToken,
                    cartToken = cartToken,
                )
            } else {
                response.rpcProducts
            }

            Resolved(
                recommendedProducts = recommendedProducts,
                settingsToAssignOnView = response.settingsToAssignOnView,
            )
        } catch (e: Exception) {
            logger.error(
                throwable = e,
                message = "Unable to resolve Complete-Your-Cart recommendations",
                metadata = CustomLogDetails.metadata(
                    "brandToken" to brandToken,
                    "cartToken" to cartToken,
                    "requestId" to requestId,
                ),
            )
            RetrievalError
        }
    }

    private fun cartsProductTokens(cartToken: Token<CART>, brandToken: Token<BRAND>): List<Token<PRODUCT>>? = try {
        cartClient.getCartItemsProductTokenInCart(
            cartToken = cartToken,
            addedAfter = null,
            maxResults = Int.MAX_VALUE,
            brandToken = brandToken,
        ).mapNotNull { it.productToken?.toToken<PRODUCT>() }
    } catch (e: Exception) {
        slowLogger.warn(
            key = "cart-recommendations-carts-read-failed",
            throwable = e,
            messageSupplier = { "Unable to read cart anchors from carts, using the replica" },
            metadataSupplier = { cartLogMetadata(cartToken, brandToken) },
        )
        null
    }

    private fun replicatedCartContainsAll(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        productTokens: List<Token<PRODUCT>>,
        replicatedProductTokens: () -> List<Token<PRODUCT>>,
    ): Boolean = try {
        replicatedProductTokens().containsAll(productTokens)
    } catch (e: Exception) {
        slowLogger.warn(
            key = "cart-recommendations-replica-read-failed",
            throwable = e,
            messageSupplier = { "Unable to read the replicated cart, keeping search order" },
            metadataSupplier = { cartLogMetadata(cartToken, brandToken) },
        )
        false
    }

    private fun replicatedCartProductTokens(cartToken: Token<CART>, brandToken: Token<BRAND>): List<Token<PRODUCT>> =
        transactor.callReplicaReadOnly { session ->
            CartItemQueries.productTokensInCartMostRecentFirst(session, cartToken, brandToken)
        }
}

private fun cartLogMetadata(cartToken: Token<CART>, brandToken: Token<BRAND>): Map<String, Any> =
    CustomLogDetails.metadata("brandToken" to brandToken, "cartToken" to cartToken)
