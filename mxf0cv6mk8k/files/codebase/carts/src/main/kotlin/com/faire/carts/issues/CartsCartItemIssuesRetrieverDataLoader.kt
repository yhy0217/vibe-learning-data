package com.faire.carts.issues

import com.faire.carts.persistence.CartItemIssueQueries
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProductCollectionTable
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductTesterPrice
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsCartItemIssuesRetrieverDataLoader @Inject constructor(
    private val cartProductLoader: CartProductLoader,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : CartItemIssuesRetriever.DataLoader {
    override fun loadAsyncCartItemIssues(
        cartToken: Token<CART>,
        cartItemTokens: Collection<Token<CART_ITEM>>,
        includeRegionRestrictions: Boolean,
    ): Map<String, Set<CartItemIssue>> {
        return transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssues(session, cartToken, cartItemTokens)
                .groupBy(
                    // This will deduplicate issues with full value equality
                    { it.prepackOrCartItemToken() },
                    { wireAdapter.toWire(it) },
                )
                .mapValues { (_, issues) ->
                    issues.filter { includeRegionRestrictions || it.reason != CartItemIssue.Reason.REGION_RESTRICTED_ITEM }.toSet()
                }
        }
    }

    override fun loadProductTesterPrices(
        productTokens: List<Token<PRODUCT>>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT>, List<ProductTesterPrice>> {
        val products = cartProductLoader.loadCartProductsForRetrieval(productTokens, localeKey)
        return products.mapValues { it.value.testerPrices }
    }

    override fun loadPrepacks(productCollectionTokens: List<Token<PREPACK>>): Set<Token<PREPACK>> {
        return transactor.callReplicaReadOnly { session ->
            productCollectionTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { productCollectionTokensChunk ->
                    session.createYawnProjectedCriteria(DbProductCollectionTable) { productCollections ->
                        addIn(productCollections.token, productCollectionTokensChunk)
                        addEq(productCollections.type, ProductCollection.Type.PREPACK)
                        project(productCollections.token)
                    }.set()
                }
                .toSet()
        }
    }
}
