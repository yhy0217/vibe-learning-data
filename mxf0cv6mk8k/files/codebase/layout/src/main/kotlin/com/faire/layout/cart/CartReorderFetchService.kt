package com.faire.layout.cart

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.time.Clock
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_MAX_PRODUCTS
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.persistence.CartItemQueries
import com.faire.layout.persistence.DbRetailerPurchasedProductTable
import com.faire.orders.RetailerPurchasedProductPurchaseState
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.proto.layout.LayoutRetailer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * LayoutElement-free data-fetch layer for the cart-details reorder carousel, used by
 * [CartDetailsPageReorderSduiProducerRecommender].
 */
@Singleton
class CartReorderFetchService @Inject internal constructor(
    private val settings: Settings,
    private val transactor: Transactor,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val clock: Clock,
) {
    data class CandidateResult(
        val candidateTokens: Set<Token<PRODUCT>>,
        val layoutRetailer: LayoutRetailer?,
    )

    fun fetchPreviouslyOrderedCandidates(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): CandidateResult? {
        val lookbackDays = settings.get(CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS)
        val maxProducts = settings.get(CART_PAGE_REORDER_CAROUSEL_MAX_PRODUCTS)
        val minProducts = settings.get(CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS)
        val layoutRetailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken)
        val candidates = transactor.callReplicaReadOnly { session ->
            fetchPreviouslyOrderedProductTokens(
                session = session,
                retailerToken = retailerToken,
                brandToken = brandToken,
                lookbackDays = lookbackDays,
                maxProducts = maxProducts,
            )
        }
        if (candidates.size < minProducts) return null
        return CandidateResult(candidateTokens = candidates, layoutRetailer = layoutRetailer)
    }

    fun removeProductTokensAlreadyInCart(
        rankedTokenIds: List<String>,
        activeCartToken: Token<CART>?,
        brandToken: Token<BRAND>,
    ): List<String>? {
        val minProducts = settings.get(CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS)
        activeCartToken
            ?: return if (rankedTokenIds.size >= minProducts) rankedTokenIds else null
        val inCartIds = transactor.callReplicaReadOnly { session ->
            CartItemQueries.productTokensInCartMostRecentFirst(session, activeCartToken, brandToken)
        }.mapToSet { it.id }
        val filtered = rankedTokenIds.filter { it !in inCartIds }
        return if (filtered.size < minProducts) null else filtered
    }

    private fun fetchPreviouslyOrderedProductTokens(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        lookbackDays: Int,
        maxProducts: Int,
    ): Set<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbRetailerPurchasedProductTable) { row ->
            val products = join(row.product)

            addEq(row.cid.retailerToken, retailerToken)
            addEq(row.brandToken, brandToken)
            addEq(row.purchaseState, RetailerPurchasedProductPurchaseState.ORDERED)
            addEq(products.lifecycleState, Product.LifecycleState.PUBLISHED)
            addEq(products.state, Product.State.FOR_SALE)

            if (lookbackDays > 0) {
                val lookbackCutoff = clock.currentDateTime().minusDays(lookbackDays)
                addIsNotNull(row.lastOrderedAt)
                addLt(row.lastOrderedAt, lookbackCutoff)
            }

            orderDesc(row.lastOrderedAt)

            project(row.cid.productToken)
        }.maxResults(maxProducts).set()
    }
}
