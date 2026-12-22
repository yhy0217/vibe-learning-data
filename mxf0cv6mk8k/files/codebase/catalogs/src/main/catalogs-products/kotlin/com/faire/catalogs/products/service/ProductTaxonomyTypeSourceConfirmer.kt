package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductTaxonomyTypeSourceTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession.Companion.BATCH_FETCH_CHUNK_SIZE
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductTaxonomyTypeSource

/**
 * Confirms the taxonomy type source for products being updated: any source currently
 * [ProductTaxonomyTypeSource.Status.INFERRED_BY_DS] is promoted to
 * [ProductTaxonomyTypeSource.Status.CONFIRMED_BY_BRAND], because a brand editing the product is an
 * implicit confirmation of its inferred taxonomy type.
 */
internal object ProductTaxonomyTypeSourceConfirmer {
    fun confirmInferredTaxonomyTypes(session: WriteSession, productTokens: List<Token<PRODUCT>>) {
        for (chunkedProductTokens in productTokens.chunked(BATCH_FETCH_CHUNK_SIZE)) {
            val dbTaxonomyTypeSources = session.createYawnCriteria(DbCatalogProductTaxonomyTypeSourceTable) { taxonomyTypeSource ->
                addIn(taxonomyTypeSource.productToken, chunkedProductTokens)
                addEq(taxonomyTypeSource.status, ProductTaxonomyTypeSource.Status.INFERRED_BY_DS)
            }.list()
            for (dbTaxonomyTypeSource in dbTaxonomyTypeSources) {
                dbTaxonomyTypeSource.status = ProductTaxonomyTypeSource.Status.CONFIRMED_BY_BRAND
                session.update(dbTaxonomyTypeSource)
            }
        }
    }
}
