package com.faire.layout.badges

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.DbRetailerPurchasedProductTable
import com.faire.layout.persistence.ProductsQueries
import com.faire.orders.RetailerPurchasedProductPurchaseState
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutPreviouslyOrderedProductsFetcher @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun getPreviouslyOrderedProductTokens(
        retailerToken: Token<RETAILER>,
        productTokens: Collection<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        return productTokens
            .chunked(ProductsQueries.maxNumbersOfTokensPerQuery())
            .flatMapTo(mutableSetOf()) { chunkedProductTokens ->
                transactor.callReplicaReadOnly { session ->
                    session.createYawnProjectedCriteria(DbRetailerPurchasedProductTable) { row ->
                        addEq(row.cid.retailerToken, retailerToken)
                        addIn(row.cid.productToken, chunkedProductTokens)
                        addEq(row.purchaseState, RetailerPurchasedProductPurchaseState.ORDERED)
                        addIsNotNull(row.lastDeliveredAt)
                        project(row.cid.productToken)
                    }.list()
                }
            }
    }
}
