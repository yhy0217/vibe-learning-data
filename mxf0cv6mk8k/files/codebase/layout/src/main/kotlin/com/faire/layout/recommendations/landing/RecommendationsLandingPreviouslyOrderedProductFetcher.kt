package com.faire.layout.recommendations.landing

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.DbRetailerPurchasedProductTable
import com.faire.orders.RetailerPurchasedProductPurchaseState
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.yawn.query.YawnQueryOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RecommendationsLandingPreviouslyOrderedProductFetcher @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun getMostRecentlyOrderedProductTokens(
        retailerToken: Token<RETAILER>,
        maxProducts: Int,
    ): List<Token<PRODUCT>> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbRetailerPurchasedProductTable) { row ->
                val products = join(row.product)

                addEq(row.cid.retailerToken, retailerToken)
                addEq(row.purchaseState, RetailerPurchasedProductPurchaseState.ORDERED)
                addEq(products.lifecycleState, Product.LifecycleState.PUBLISHED)
                addEq(products.state, Product.State.FOR_SALE)
                addIsNotNull(row.lastOrderedAt)
                addIsNotNull(row.lastDeliveredAt)

                order(YawnQueryOrder.desc(row.lastOrderedAt), YawnQueryOrder.asc(row.cid.productToken))

                project(row.cid.productToken)
            }.maxResults(maxProducts).list()
        }
    }
}
