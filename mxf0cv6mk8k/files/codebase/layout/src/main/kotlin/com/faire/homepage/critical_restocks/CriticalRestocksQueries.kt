package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.DbProductTable
import com.faire.layout.persistence.DbRetailerPurchasedProductTable
import com.faire.layout.persistence.ProductsQueries
import com.faire.orders.RetailerPurchasedProductPurchaseState
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

private val MAX_TOKENS_PER_QUERY = ProductsQueries.maxNumbersOfTokensPerQuery()

internal object CriticalRestocksQueries {
    fun findLastPurchasesByProduct(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        productTokens: Collection<Token<PRODUCT>>,
        orderedSince: DateTime,
    ): Map<Token<PRODUCT>, CriticalRestocksLastPurchase> {
        return productTokens.chunked(MAX_TOKENS_PER_QUERY).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbRetailerPurchasedProductTable) { purchases ->
                addEq(purchases.cid.retailerToken, retailerToken)
                addIn(purchases.cid.productToken, chunk)
                addEq(purchases.purchaseState, RetailerPurchasedProductPurchaseState.ORDERED)
                addIsNotNull(purchases.lastOrderedAt)
                addGe(purchases.lastOrderedAt, orderedSince)
                project(
                    YawnProjections.triple(
                        purchases.cid.productToken,
                        purchases.lastOrderedAt,
                        purchases.lastPendingAt,
                    ),
                )
            }.list()
        }.mapNotNull { (productToken, lastOrderedAt, lastPendingAt) ->
            if (productToken == null || lastOrderedAt == null) {
                null
            } else {
                productToken to CriticalRestocksLastPurchase(
                    lastOrderedAt = lastOrderedAt,
                    lastPendingAt = lastPendingAt,
                )
            }
        }.toMap()
    }

    fun findForSaleProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        return productTokens.chunked(MAX_TOKENS_PER_QUERY).flatMapTo(mutableSetOf()) { chunk ->
            session.createYawnProjectedCriteria(DbProductTable) { products ->
                addIn(products.token, chunk)
                addEq(products.lifecycleState, Product.LifecycleState.PUBLISHED)
                addEq(products.state, Product.State.FOR_SALE)
                project(products.token)
            }.list()
        }
    }
}
