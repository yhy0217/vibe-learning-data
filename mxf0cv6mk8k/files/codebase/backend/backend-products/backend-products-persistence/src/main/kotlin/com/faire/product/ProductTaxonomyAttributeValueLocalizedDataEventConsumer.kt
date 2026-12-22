// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.DbBackendProductTaxonomyAttributeValue
import com.faire.taxonomy.DbBackendProductTaxonomyAttributeValue_DbLocalizedDataTable
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import kotlin.collections.toPair

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class ProductTaxonomyAttributeValueLocalizedDataEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBackendProductTaxonomyAttributeValue.DbLocalizedData,
        ProductTaxonomyAttributeValueLocalizedDataEvent,
        ProductTaxonomyAttributeValueLocalizedDataEventConsumer.ProductTaxonomyAttributeValueLocalizedDataKey,
        >() {

    override fun shouldConsume(event: ProductTaxonomyAttributeValueLocalizedDataEvent): Boolean = true

    override fun toEntityKey(
        event: ProductTaxonomyAttributeValueLocalizedDataEvent,
    ): ProductTaxonomyAttributeValueLocalizedDataKey {
        return ProductTaxonomyAttributeValueLocalizedDataKey(
            productToken = event.productToken,
            taxonomyAttributeToken = event.taxonomyAttributeToken,
            taxonomyAttributeValueToken = event.taxonomyAttributeValueToken,
            localeId = event.localeKey.toLocaleId(),
        )
    }

    override fun groupBatches(
        events: Map<ProductTaxonomyAttributeValueLocalizedDataKey, ProductTaxonomyAttributeValueLocalizedDataEvent>,
    ): Iterable<Map<ProductTaxonomyAttributeValueLocalizedDataKey, ProductTaxonomyAttributeValueLocalizedDataEvent>> {
        val eventsByBrandTokenAndProductToken = events.entries.groupBy { (_, ev) -> ev.brandToken to ev.productToken }

        return eventsByBrandTokenAndProductToken.entries.asSequence()
            .map { (_, eventsEntries) -> eventsEntries.associate { it.toPair() } }
            .asIterable()
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<ProductTaxonomyAttributeValueLocalizedDataKey>,
    ): Map<
        ProductTaxonomyAttributeValueLocalizedDataKey,
        DbBackendProductTaxonomyAttributeValue.DbLocalizedData,
        > {
        return entityKeys.asSequence().chunked(CHUNK_SIZE) { chunk ->
            session.createYawnCriteria(DbBackendProductTaxonomyAttributeValue_DbLocalizedDataTable) { localizedData ->
                val tavs = join(localizedData.productTaxonomyAttributeValue)

                addOr(
                    *chunk.map { key ->
                        YawnRestrictions.and(
                            YawnRestrictions.eq(tavs.productToken, key.productToken),
                            YawnRestrictions.eq(tavs.taxonomyAttributeToken, key.taxonomyAttributeToken),
                            YawnRestrictions.eq(localizedData.localeId, key.localeId),
                            if (key.taxonomyAttributeValueToken != null) {
                                YawnRestrictions.eq(tavs.taxonomyAttributeValueToken, key.taxonomyAttributeValueToken)
                            } else {
                                YawnRestrictions.isNull(tavs.taxonomyAttributeValueToken)
                            },
                        )
                    }.toTypedArray(),
                )
            }.list()
        }
            .flatten()
            .associateBy { dbObject ->
                ProductTaxonomyAttributeValueLocalizedDataKey(
                    productToken = dbObject.productTaxonomyAttributeValue.productToken,
                    taxonomyAttributeToken = dbObject.productTaxonomyAttributeValue.taxonomyAttributeToken,
                    taxonomyAttributeValueToken = dbObject.productTaxonomyAttributeValue.taxonomyAttributeValueToken,
                    localeId = dbObject.localeId,
                )
            }
    }

    @VisibleForTesting
    internal var CHUNK_SIZE = 50

    internal data class ProductTaxonomyAttributeValueLocalizedDataKey(
        val productToken: Token<PRODUCT>,
        val taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
        val taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
        val localeId: String,
    )
}
