package com.faire.catalogs.products.taxonomy.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductTaxonomyTypeSource

/**
 * Provides updates to the taxonomy of a product.
 */
interface ProductTaxonomyTypeUpdater {
    fun updateTaxonomyType(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        newTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        taxonomyTypeSourceStatus: ProductTaxonomyTypeSource.Status? = null,
    )

    fun createOrUpdateCategoryTreeNodeProducts(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    )
}
