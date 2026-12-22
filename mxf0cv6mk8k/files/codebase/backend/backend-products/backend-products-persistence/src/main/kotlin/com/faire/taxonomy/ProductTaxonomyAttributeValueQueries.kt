package com.faire.taxonomy

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductAttributeValueSource

object ProductTaxonomyAttributeValueQueries :
    EntityQueries<DbBackendProductTaxonomyAttributeValue>(
        DbBackendProductTaxonomyAttributeValue::class.java,
    ) {
    fun singleOrNull(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
        taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
        source: ProductAttributeValueSource = ProductAttributeValueSource.BRAND_TAG,
    ): DbBackendProductTaxonomyAttributeValue? {
        return session.createYawnCriteria(DbBackendProductTaxonomyAttributeValueTable) { attributeValues ->
            addEq(attributeValues.productToken, productToken)
            val taxonomyAttributes = join(attributeValues.taxonomyAttribute)
            addEq(taxonomyAttributes.token, taxonomyAttributeToken)
            addEq(attributeValues.source, source)
            if (taxonomyAttributeValueToken != null) {
                val taxonomyAttributeValues = join(attributeValues.taxonomyAttributeValue)
                addEq(taxonomyAttributeValues.token, taxonomyAttributeValueToken)
            }
        }.uniqueResult()
    }
}
