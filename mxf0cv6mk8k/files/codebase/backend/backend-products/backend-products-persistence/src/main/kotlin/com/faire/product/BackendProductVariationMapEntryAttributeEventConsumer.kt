// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.taxonomy.ProductVariationMapEntryAttributeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.DbBackendProductVariationMapEntryAttribute
import com.faire.taxonomy.DbBackendProductVariationMapEntryAttributeTable
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.PRODUCTS)
internal class BackendProductVariationMapEntryAttributeEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBackendProductVariationMapEntryAttribute,
        ProductVariationMapEntryAttributeEvent,
        BackendProductVariationMapEntryAttributeEventConsumer.EventKey,
        >() {
    override fun toEntityKey(event: ProductVariationMapEntryAttributeEvent): EventKey {
        return EventKey(event.productToken, event.productVariationName)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<EventKey>,
    ): Map<EventKey, DbBackendProductVariationMapEntryAttribute> {
        return entityKeys.asSequence()
            .chunked(CHUNK_SIZE) { chunk ->
                val productTokens = chunk.map { it.productToken }
                val productVariationNames = chunk.map { it.productVariationName }

                session.createYawnCriteria(DbBackendProductVariationMapEntryAttributeTable) { attributes ->
                    addIn(attributes.productToken, productTokens)
                    addIn(attributes.productVariationName, productVariationNames)
                }.list()
            }.flatten()
            .associateBy {
                EventKey(it.productToken, it.productVariationName)
            }
    }

    data class EventKey(
        val productToken: Token<PRODUCT>,
        val productVariationName: String,
    )
}
