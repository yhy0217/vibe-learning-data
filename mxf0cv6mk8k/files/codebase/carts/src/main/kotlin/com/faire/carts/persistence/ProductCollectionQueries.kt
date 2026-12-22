package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.ProductCollection
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections

internal object ProductCollectionQueries :
    EntityWithTokenQueries<DbProductCollection, PREPACK>(DbProductCollection::class.java) {
    fun findPrePacksByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        publishedOnly: Boolean = true,
    ): List<DbProductCollection> {
        return productOptionTokens.chunked(CrdbConstants.READ_BATCH_SIZE).flatMap { chunk ->
            findPrePackByOptionToken(session, chunk, publishedOnly)
        }
    }

    private fun findPrePackByOptionToken(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        publishedOnly: Boolean = true,
    ): List<DbProductCollection> {
        return session.createYawnCriteria(DbProductCollectionTable) { productCollections ->
            val items = join(productCollections.items)
            addIn(items.productOptionToken, productOptionTokens)
            addEq(productCollections.type, ProductCollection.Type.PREPACK)
            if (publishedOnly) {
                addEq(productCollections.state, ProductCollection.State.PUBLISHED)
            }
            addNotEq(productCollections.state, ProductCollection.State.DELETED)
            orderAsc(productCollections.token)
        }.list()
    }

    @YawnProjection
    internal data class PrepackItemQuantity(
        val productCollectionToken: Token<PREPACK>,
        val itemQuantityPerPrepack: Long,
    )
    fun getPrepackItemQuantityByToken(
        session: ReadSession,
        productCollectionTokens: Collection<Token<PREPACK>>,
    ): Map<Token<PREPACK>, Long> {
        val result = productCollectionTokens.chunked(CrdbConstants.READ_BATCH_SIZE).flatMap { collectionTokenChunk ->
            session.createYawnProjectedCriteria(DbProductCollectionTable) { pc ->
                val items = join(pc.items)
                addIn(pc.token, collectionTokenChunk)
                project(
                    ProductCollectionQueries_PrepackItemQuantityProjection.create(
                        productCollectionToken = YawnProjections.groupBy(pc.token),
                        itemQuantityPerPrepack = YawnProjections.sum(items.quantity),
                    ),
                )
            }.list()
        }
        return result.associateBy({ it.productCollectionToken }, { it.itemQuantityPerPrepack })
    }
}
