package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductMetafield
import com.faire.layout.persistence.DbProductMetafieldTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.ProductMetafieldEvent
import com.faire.yawn.query.YawnRestrictions.and
import com.faire.yawn.query.YawnRestrictions.eq
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CHUNK_SIZE = 50

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class ProductMetafieldEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbProductMetafield,
        ProductMetafieldEvent,
        ProductMetafieldEventConsumer.ProductMetafieldKey,
        >() {

    override fun toEntityKey(event: ProductMetafieldEvent): ProductMetafieldKey {
        return ProductMetafieldKey(
            productToken = event.productToken,
            name = event.name,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<ProductMetafieldKey>,
    ): Map<ProductMetafieldKey, DbProductMetafield> {
        return entityKeys.asSequence().chunked(CHUNK_SIZE) { chunk ->
            session.createYawnCriteria(DbProductMetafieldTable) { metafields ->
                val conjunctions = chunk.map { key ->
                    and(
                        eq(metafields.productToken, key.productToken),
                        eq(metafields.name, key.name),
                    )
                }

                addOr(conjunctions)
            }.list()
        }
            .flatten()
            .associateBy { metafield ->
                ProductMetafieldKey(
                    productToken = metafield.productToken,
                    name = metafield.name,
                )
            }
    }

    internal data class ProductMetafieldKey(
        val productToken: Token<PRODUCT>,
        val name: String,
    )
}
