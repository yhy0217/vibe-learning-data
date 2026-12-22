package com.faire.catalogs.persistence.tax.service

import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.persistence.tax.queries.TaxonomyTypeAvalaraTaxCodeQueries
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXES)

@TagProductArea(ProductArea.TAXES)
@Singleton
class CategoryToTaxCodeMappingPersister @Inject internal constructor(
    private val transactor: Transactor,
    private val taxonomyTypeAvalaraTaxCodeFactory: DbTaxonomyTypeAvalaraTaxCode.Factory,
) {
    fun createOrUpdate(row: CategoryToTaxCodeMappingRow) {
        transactor.callPrimary { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.getTypeByTokenOrNull(session, row.taxonomyTypeToken)
            if (dbTaxonomyType == null) {
                logger.warn("CategoryToTaxCodeMappingPersister: no taxonomy type for token=${row.taxonomyTypeToken.id}, skipping")
                return@callPrimary
            }
            val existing = TaxonomyTypeAvalaraTaxCodeQueries.findByTaxonomyTypeTokenOrNull(session, row.taxonomyTypeToken)
            if (existing == null) {
                taxonomyTypeAvalaraTaxCodeFactory.create(
                    session = session,
                    taxonomyTypeToken = dbTaxonomyType.token,
                    avalaraTaxCode = row.recommendedAvataxCode,
                    isRisky = false,
                )
            } else {
                existing.updateAvalaraTaxCode(row.recommendedAvataxCode)
                session.update(existing)
            }
        }
    }
}
