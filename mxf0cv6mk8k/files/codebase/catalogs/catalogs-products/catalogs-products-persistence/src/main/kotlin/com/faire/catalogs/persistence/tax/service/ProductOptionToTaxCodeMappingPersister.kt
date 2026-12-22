package com.faire.catalogs.persistence.tax.service

import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCode
import com.faire.catalogs.persistence.tax.queries.ProductOptionAvalaraTaxCodeQueries
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val BACKFILL_SOURCE = "backfill"

private val logger = Logger.getLogger(ProductArea.TAXES)

/**
 * Creates or updates the product option → Avalara tax code mapping from a CSV row.
 * Call from backfill or from any future automated pipeline.
 */
@TagProductArea(ProductArea.TAXES)
@Singleton
class ProductOptionToTaxCodeMappingPersister @Inject internal constructor(
    private val transactor: Transactor,
    private val productOptionAvalaraTaxCodeFactory: DbProductOptionAvalaraTaxCode.Factory,
) {
    /**
     * Create or update [DbProductOptionAvalaraTaxCode] by product option token.
     */
    fun createOrUpdate(row: ProductOptionToTaxCodeMappingRow) {
        transactor.callPrimary { session ->
            val dbProductOption = ProductOptionQueries.findByTokenOrNull(session, row.productOptionToken)
            if (dbProductOption == null) {
                logger.warn("ProductOptionToTaxCodeMappingPersister: no product option for token=${row.productOptionToken.id}, skipping")
                return@callPrimary
            }
            val existing = ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(session, row.productOptionToken)
            if (existing == null) {
                productOptionAvalaraTaxCodeFactory.create(
                    session = session,
                    productOptionToken = dbProductOption.token,
                    avalaraTaxCode = row.recommendedAvataxCode,
                    source = BACKFILL_SOURCE,
                    batchId = null,
                )
            } else {
                existing.setAvalaraTaxCode(row.recommendedAvataxCode, BACKFILL_SOURCE, batchId = null)
                session.update(existing)
            }
        }
    }
}
