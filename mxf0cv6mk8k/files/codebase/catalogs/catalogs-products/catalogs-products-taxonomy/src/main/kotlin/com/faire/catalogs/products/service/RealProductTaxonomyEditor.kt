package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.products.taxonomy.api.ProductTaxonomyEditor
import com.faire.catalogs.products.taxonomy.api.ProductTaxonomyTypeUpdater
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.proto.data.ProductTaxonomyTypeSource
import com.faire.taxonomy.BaseTaxonomyLoader
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductTaxonomyEditor @Inject internal constructor(
    private val taxonomyLoader: BaseTaxonomyLoader,
    private val productTaxonomyTypeUpdater: ProductTaxonomyTypeUpdater,
) : ProductTaxonomyEditor {
    override fun createProductTaxonomy(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        taxonomyTypeSourceStatus: ProductTaxonomyTypeSource.Status?,
    ) {
        updateProductTaxonomy(
            session = session,
            productToken = productToken,
            taxonomyTypeToken = taxonomyTypeToken,
            taxonomyTypeSourceStatus = taxonomyTypeSourceStatus,
            allowNullTaxonomyTypeWrites = true,
        )
    }

    override fun updateProductTaxonomy(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        taxonomyTypeSourceStatus: ProductTaxonomyTypeSource.Status?,
        allowNullTaxonomyTypeWrites: Boolean,
        productCreationSource: ProductCreationSource?,
    ) {
        if (taxonomyTypeToken == null) {
            if (allowNullTaxonomyTypeWrites) {
                // We want updateTaxonomyType to be executed to generate a feedback
                productTaxonomyTypeUpdater.updateTaxonomyType(
                    session = session,
                    productToken = productToken,
                    newTaxonomyTypeToken = null,
                    taxonomyTypeSourceStatus = taxonomyTypeSourceStatus,
                )
            }

            return
        }

        val dbTaxonomyType = taxonomyLoader.getTaxonomyTypeOrNull(session, taxonomyTypeToken)
            ?: throwNoTaxonomyFoundError(taxonomyTypeToken)

        productTaxonomyTypeUpdater.updateTaxonomyType(
            session = session,
            productToken = productToken,
            newTaxonomyTypeToken = dbTaxonomyType.token,
            taxonomyTypeSourceStatus = taxonomyTypeSourceStatus,
        )
    }

    private fun throwNoTaxonomyFoundError(taxonomyTypeToken: Token<TAXONOMY_TYPE>): Nothing {
        throw badRequest(
            "Could not resolve taxonomy type $taxonomyTypeToken",
        )
    }
}
