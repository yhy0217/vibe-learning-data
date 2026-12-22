package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.persistence.DbProductTaxonomyAttributeValueTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.taxonomy.ProductAttributeFetcher
import com.faire.taxonomy.ProductAttributeFetcher_ProductAttributeResultProjection
import com.faire.taxonomy.ProductTaxonomyAttributeValueSourceSelector
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutProductAttributeFetcher @Inject constructor(
    transactor: Transactor,
    productTaxonomyAttributeValueSourceSelector: ProductTaxonomyAttributeValueSourceSelector,
) : ProductAttributeFetcher(transactor, productTaxonomyAttributeValueSourceSelector) {

    override fun getAttributesForSource(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
        excludeIsFilterable: Boolean,
        sources: Set<ProductAttributeValueSource>,
    ): Map<Token<PRODUCT>, Map<ProductAttributeValueSource, List<ProductAttributeResult>>> {
        return productTokens.chunked(100)
            .asSequence()
            .flatMap { productTokensChunk ->
                session.createYawnProjectedCriteria(DbProductTaxonomyAttributeValueTable) { values ->
                    val taxonomyAttribute = join(values.taxonomyAttribute)
                    val taxonomyAttributeValue = join(values.taxonomyAttributeValue)

                    addIn(values.productToken, productTokensChunk)
                    addEq(values.deleted, false)
                    addIn(values.source, sources)
                    addEq(taxonomyAttribute.deleted, false)
                    addEq(taxonomyAttributeValue.deleted, false)

                    if (excludeIsFilterable) {
                        addEq(taxonomyAttribute.isFilterable, true)
                    }

                    project(
                        ProductAttributeFetcher_ProductAttributeResultProjection.create(
                            productToken = values.productToken,
                            taxonomyAttributeToken = taxonomyAttribute.token,
                            taxonomyAttributeName = taxonomyAttribute.name,
                            taxonomyAttributeValueToken = taxonomyAttributeValue.token,
                            taxonomyAttributeValue = taxonomyAttributeValue.value,
                            source = values.source,
                            taxonomyAttributeSlug = taxonomyAttribute.slug,
                            taxonomyAttributeValueSlug = taxonomyAttributeValue.slug,
                        ),
                    )
                }.list().asSequence()
            }
            .groupBy { it.productToken }
            .mapValues { (_, value) -> value.groupBy { it.source } }
    }
}
