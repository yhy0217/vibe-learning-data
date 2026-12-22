// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.taxonomy.DbBackendProductTaxonomyAttributeValue
import com.faire.taxonomy.DbBackendProductTaxonomyAttributeValueTable
import com.faire.yawn.query.YawnRestrictions.and
import com.faire.yawn.query.YawnRestrictions.eq
import com.faire.yawn.query.YawnRestrictions.isNull
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class ProductTaxonomyAttributeValueEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBackendProductTaxonomyAttributeValue,
        ProductTaxonomyAttributeValueEvent,
        ProductTaxonomyAttributeValueEventConsumer.ProductTaxonomyAttributeValueKey,
        >() {

    override fun shouldConsume(event: ProductTaxonomyAttributeValueEvent): Boolean = true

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
    ): Map<ProductTaxonomyAttributeValueKey, DbBackendProductTaxonomyAttributeValue> {
        return entityKeys.asSequence().chunked(CHUNK_SIZE) { chunk ->
            session.createYawnCriteria(DbBackendProductTaxonomyAttributeValueTable) { attributeValues ->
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

    @VisibleForTesting
    internal var CHUNK_SIZE = 50

    internal data class ProductTaxonomyAttributeValueKey(
        val productToken: Token<PRODUCT>,
        val taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
        val taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
        val source: ProductAttributeValueSource,
    )
}
