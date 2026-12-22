// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.taxonomy.ProductVariationMapEntryValueAttributeValueEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.taxonomy.DbBackendProductVariationMapEntryValueAttributeValue
import com.faire.taxonomy.DbBackendProductVariationMapEntryValueAttributeValueTable
import com.faire.taxonomy.DbBackendProductVariationMapEntryValueAttributeValueTableDefType
import com.faire.yawn.query.YawnQueryCriterion
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.PRODUCTS)
internal class BackendProductVariationMapEntryValueAttributeValueEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBackendProductVariationMapEntryValueAttributeValue,
        ProductVariationMapEntryValueAttributeValueEvent,
        BackendProductVariationMapEntryValueAttributeValueEventConsumer.ProductVariationMapEntryValueAttributeValueEventKey,
        >() {
    override fun toEntityKey(
        event: ProductVariationMapEntryValueAttributeValueEvent,
    ): ProductVariationMapEntryValueAttributeValueEventKey {
        return ProductVariationMapEntryValueAttributeValueEventKey(
            productToken = event.productToken,
            productVariationName = event.productVariationName,
            productVariationValue = event.productVariationValue,
            taxonomyAttributeValueToken = event.taxonomyAttributeValueToken,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<ProductVariationMapEntryValueAttributeValueEventKey>,
    ): Map<
        ProductVariationMapEntryValueAttributeValueEventKey,
        DbBackendProductVariationMapEntryValueAttributeValue,
        > {
        return entityKeys.asSequence()
            .chunked(CHUNK_SIZE) { chunk ->
                session.createYawnCriteria(DbBackendProductVariationMapEntryValueAttributeValueTable) { attrs ->
                    when {
                        chunk.size == 1 -> add(individualCriteria(attrs, chunk.single()))
                        chunk.size > 1 -> addOr(chunk.map { individualCriteria(attrs, it) })
                    }
                }.list()
            }.flatten()
            .associateBy { attributeValue ->
                ProductVariationMapEntryValueAttributeValueEventKey(
                    productToken = attributeValue.productToken,
                    productVariationName = attributeValue.productVariationName,
                    productVariationValue = attributeValue.productVariationValue,
                    taxonomyAttributeValueToken = attributeValue.taxonomyAttributeValueToken,
                )
            }
    }

    private fun individualCriteria(
        attrs: DbBackendProductVariationMapEntryValueAttributeValueTableDefType,
        entityKey: ProductVariationMapEntryValueAttributeValueEventKey,
    ): YawnQueryCriterion<DbBackendProductVariationMapEntryValueAttributeValue> {
        val productTokenCriterion = entityKey.productToken?.let { YawnRestrictions.eq(attrs.productToken, it) }
            ?: YawnRestrictions.isNull(attrs.productToken)
        val taxonomyTokenCriterion = entityKey.taxonomyAttributeValueToken
            ?.let { YawnRestrictions.eq(attrs.taxonomyAttributeValueToken, it) }
            ?: YawnRestrictions.isNull(attrs.taxonomyAttributeValueToken)
        return YawnRestrictions.and(
            productTokenCriterion,
            YawnRestrictions.eq(attrs.productVariationName, entityKey.productVariationName),
            YawnRestrictions.eq(attrs.productVariationValue, entityKey.productVariationValue),
            taxonomyTokenCriterion,
        )
    }

    internal data class ProductVariationMapEntryValueAttributeValueEventKey(
        val productToken: Token<PRODUCT>?,
        val productVariationName: String,
        val productVariationValue: String,
        val taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
    )
}
