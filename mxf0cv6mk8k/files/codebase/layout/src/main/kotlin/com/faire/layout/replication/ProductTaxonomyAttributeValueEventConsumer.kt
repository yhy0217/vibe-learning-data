package com.faire.layout.replication

import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductTaxonomyAttributeValue
import com.faire.layout.persistence.DbProductTaxonomyAttributeValueTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.yawn.query.YawnRestrictions.and
import com.faire.yawn.query.YawnRestrictions.eq
import com.faire.yawn.query.YawnRestrictions.isNull
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CHUNK_SIZE = 50

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class ProductTaxonomyAttributeValueEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbProductTaxonomyAttributeValue,
        ProductTaxonomyAttributeValueEvent,
        ProductTaxonomyAttributeValueEventConsumer.ProductTaxonomyAttributeValueKey,
        >() {

    override fun toEntityKey(event: ProductTaxonomyAttributeValueEvent): ProductTaxonomyAttributeValueKey {
        return ProductTaxonomyAttributeValueKey(
            productToken = event.productToken,
            taxonomyAttributeToken = event.taxonomyAttributeToken,
            taxonomyAttributeValueToken = event.taxonomyAttributeValueToken,
            source = event.source,
        )
    }

    override fun groupBatches(
        events: Map<ProductTaxonomyAttributeValueKey, ProductTaxonomyAttributeValueEvent>,
    ): Iterable<Map<ProductTaxonomyAttributeValueKey, ProductTaxonomyAttributeValueEvent>> {
        val eventsByBrandTokenAndProductToken = events.entries.groupBy { (_, ev) -> ev.brandToken to ev.productToken }

        return eventsByBrandTokenAndProductToken.entries.asSequence()
            .map { (_, eventsEntries) -> eventsEntries.associate { it.toPair() } }
            .asIterable()
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<ProductTaxonomyAttributeValueKey>,
    ): Map<ProductTaxonomyAttributeValueKey, DbProductTaxonomyAttributeValue> {
        return entityKeys.asSequence().chunked(CHUNK_SIZE) { chunk ->
            session.createYawnCriteria(DbProductTaxonomyAttributeValueTable) { attributeValues ->
                // For each key create a conjunction predicate and combine with OR
                val conjunctions = chunk.map { key ->
                    val taxonomyAttributeValueTokenCondition = if (key.taxonomyAttributeValueToken != null) {
                        eq(attributeValues.taxonomyAttributeValueToken, key.taxonomyAttributeValueToken)
                    } else {
                        isNull(attributeValues.taxonomyAttributeValueToken)
                    }

                    and(
                        eq(attributeValues.productToken, key.productToken),
                        eq(attributeValues.taxonomyAttributeToken, key.taxonomyAttributeToken),
                        eq(attributeValues.source, key.source),
                        taxonomyAttributeValueTokenCondition,
                    )
                }

                addOr(conjunctions)
            }.list()
        }
            .flatten()
            .associateBy { dbProductTaxonomyAttributeValue ->
                ProductTaxonomyAttributeValueKey(
                    productToken = dbProductTaxonomyAttributeValue.productToken,
                    taxonomyAttributeToken = dbProductTaxonomyAttributeValue.taxonomyAttributeToken,
                    taxonomyAttributeValueToken = dbProductTaxonomyAttributeValue.taxonomyAttributeValueToken,
                    source = dbProductTaxonomyAttributeValue.source,
                )
            }
    }

    internal data class ProductTaxonomyAttributeValueKey(
        val productToken: Token<PRODUCT>,
        val taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
        val taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
        val source: ProductAttributeValueSource,
    )
}
