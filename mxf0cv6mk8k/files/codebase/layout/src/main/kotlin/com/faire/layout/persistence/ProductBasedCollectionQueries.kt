package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Image
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnQueryOrder

internal object ProductBasedCollectionQueries {
    fun singleOrNullByTokenAndStates(
        session: ReadSession,
        token: Token<PRODUCT_BASED_COLLECTION>,
        states: List<ProductBasedCollectionState>,
    ): DbProductBasedCollection? {
        return session.createYawnCriteria(DbProductBasedCollectionTable) { collections ->
            addEq(collections.token, token)
            addIn(collections.state, states)
            order(YawnQueryOrder.asc(collections.ordering), YawnQueryOrder.desc(collections.sourceUpdatedAt))
        }.first()
    }

    fun getFirstOrderedCollectionContainingProduct(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbProductBasedCollection? {
        return session.createYawnCriteria(DbProductBasedCollectionTable) { collections ->
            val items = join(collections.items)

            addEq(items.productToken, productToken)
            addEq(collections.state, ProductBasedCollectionState.PUBLISHED)
            addEq(collections.type, ProductBasedCollectionType.COLLECTION)
            order(YawnQueryOrder.asc(collections.ordering))
        }.first()
    }

    fun getPublishedCollectionItemsForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<PublishedCollectionItem> {
        return session.createYawnProjectedCriteria(DbProductBasedCollectionTable) { collections ->
            val items = join(collections.items)

            addEq(collections.brandToken, brandToken)
            addEq(collections.type, ProductBasedCollectionType.COLLECTION)
            addEq(collections.state, ProductBasedCollectionState.PUBLISHED)
            project(
                ProductBasedCollectionQueries_PublishedCollectionItemProjection.create(
                    collectionToken = collections.token,
                    productToken = items.productToken,
                ),
            )
        }.list()
    }

    @YawnProjection
    data class PublishedCollectionItem(
        val collectionToken: Token<PRODUCT_BASED_COLLECTION>,
        val productToken: Token<PRODUCT>,
    )

    fun getFirstImageForCollections(
        session: ReadSession,
        collectionTokens: Collection<Token<PRODUCT_BASED_COLLECTION>>,
    ): Image? {
        if (collectionTokens.isEmpty()) return null
        return session.createYawnCriteria(DbProductBasedCollectionTable) { collections ->
            addIn(collections.token, collectionTokens.toList())
            order(YawnQueryOrder.asc(collections.ordering))
        }.first()?.image?.toWire()
    }

    fun getProductsByCollectionToken(
        session: ReadSession,
        token: Token<PRODUCT_BASED_COLLECTION>,
        maxResults: Int,
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbProductBasedCollectionTable) { collections ->
            val items = join(collections.items)

            addEq(collections.token, token)
            addEq(collections.type, ProductBasedCollectionType.COLLECTION)
            order(YawnQueryOrder.asc(items.ordering))
            project(items.productToken)
        }.maxResults(maxResults).list()
    }
}
