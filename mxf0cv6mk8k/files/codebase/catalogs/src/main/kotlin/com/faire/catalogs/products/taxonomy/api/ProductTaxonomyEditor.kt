package com.faire.catalogs.products.taxonomy.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.proto.data.ProductTaxonomyTypeSource

interface ProductTaxonomyEditor {
    /**
     * Sets the initial taxonomy type for a product.
     *
     * Should only be called when initially creating a product - all other situations
     * should call [updateProductTaxonomy].
     */
    fun createProductTaxonomy(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        taxonomyTypeSourceStatus: ProductTaxonomyTypeSource.Status?,
    )

    /**
     * Updates the taxonomy type on a product.
     *
     * If allowNullTaxonomyTypeWrites is true, then allows overwriting an existing taxonomy type to null.
     */
    fun updateProductTaxonomy(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        taxonomyTypeSourceStatus: ProductTaxonomyTypeSource.Status?,
        allowNullTaxonomyTypeWrites: Boolean = false,
        productCreationSource: ProductCreationSource? = null,
    )
}
