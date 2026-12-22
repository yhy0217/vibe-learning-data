package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

private const val MAX_RECENTLY_FAVORITED_PRODUCTS = 1500

@YawnProjection
internal data class ProductTokenAndLastOrderAt(
    val productToken: Token<PRODUCT>,
    val lastOrderAt: DateTime,
)

@YawnProjection
internal data class ProductTokenAndBoardToken(
    val productToken: Token<PRODUCT>,
    val boardToken: Token<RETAILER_BOARD>,
)

@YawnProjection
internal data class SavedProductToken(
    val productToken: Token<PRODUCT>,
)

internal object RetailerBoardQueries {
    fun recentlyFavoritedProducts(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        maxResults: Int,
        favoritedAfter: DateTime? = null,
    ): Map<Token<PRODUCT>, DateTime> {
        return session.createYawnProjectedCriteria(DbRetailerBoardProductTable) { boardProducts ->
            val products = join(boardProducts.product)
            addEq(boardProducts.cid.retailerToken, retailerToken)
            addEq(products.lifecycleState, LifecycleState.PUBLISHED)
            addEq(products.state, Product.State.FOR_SALE)
            addEq(boardProducts.deleted, false)
            if (favoritedAfter != null) {
                addGe(boardProducts.createdAt, favoritedAfter)
            }
            project(
                ProductTokenAndLastOrderAtProjection.create(
                    productToken = YawnProjections.groupBy(products.token),
                    lastOrderAt = YawnProjections.max(boardProducts.createdAt),
                ),
            )
        }
            .maxResults(MAX_RECENTLY_FAVORITED_PRODUCTS)
            .list()
            .sortedByDescending { it.lastOrderAt }
            .take(maxResults)
            .associateTo(mutableMapOf()) { it.productToken to it.lastOrderAt }
    }

    fun generateBoardsPerProductsFromSavedProducts(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        retailerToken: Token<RETAILER>,
    ): Map<Token<PRODUCT>, List<Token<RETAILER_BOARD>>> {
        if (productTokens.isEmpty()) return mapOf()
        return productTokens.distinct().chunked(2000).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbRetailerBoardProductTable) { boardProducts ->
                addEq(boardProducts.cid.retailerToken, retailerToken)
                addIn(boardProducts.cid.productToken, chunk)
                addEq(boardProducts.deleted, false)
                addExists(DbRetailerSavedProductTable.forSubQuery()) { savedProducts ->
                    addEq(savedProducts.cid.retailerToken, retailerToken)
                    addEq(savedProducts.cid.productToken, boardProducts.cid.productToken)
                    addEq(savedProducts.deleted, false)
                }
                project(
                    ProductTokenAndBoardTokenProjection.create(
                        boardProducts.cid.productToken,
                        boardProducts.cid.retailerBoardToken,
                    ),
                )
            }.list()
        }.groupBy(ProductTokenAndBoardToken::productToken, ProductTokenAndBoardToken::boardToken)
    }

    fun findSavedProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        retailerToken: Token<RETAILER>,
    ): Set<Token<PRODUCT>> {
        if (productTokens.isEmpty()) return setOf()
        return productTokens.distinct().chunked(2000).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbRetailerSavedProductTable) { savedProducts ->
                addEq(savedProducts.cid.retailerToken, retailerToken)
                addIn(savedProducts.cid.productToken, chunk)
                addEq(savedProducts.deleted, false)
                project(SavedProductTokenProjection.create(savedProducts.cid.productToken))
            }.list()
        }.mapToSet { it.productToken }
    }
}
