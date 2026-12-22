package com.faire.catalogs.products.tax.classification.service

import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCode
import com.faire.catalogs.persistence.tax.queries.ProductOptionAvalaraTaxCodeQueries
import com.faire.catalogs.persistence.tax.queries.TaxonomyTypeAvalaraTaxCodeQueries
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXES)

private const val SOURCE = "AMTCC_MANUAL_CLASSIFICATION"

@Singleton
@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationResultPersister @Inject constructor(
    private val transactor: Transactor,
    private val productOptionTaxCodeFactory: DbProductOptionAvalaraTaxCode.Factory,
    private val taxonomyTypeTaxCodeFactory: DbTaxonomyTypeAvalaraTaxCode.Factory,
) {

    fun persistProductOptionResults(
        validResults: List<ProductOptionValidationOutcome.Valid>,
        batchId: String,
    ): ProductOptionPersistResult {
        var created = 0
        var updated = 0
        var skipped = 0

        for (result in validResults) {
            transactor.callPrimary { session ->
                if (!ProductOptionQueries.existsWithToken(session, result.productOptionToken)) {
                    logger.warn(
                        "AMTCC persist: no product option found, skipping",
                        mapOf("productOptionToken" to result.productOptionToken.id),
                    )
                    skipped++
                    return@callPrimary
                }

                val dbProductOptionAvalaraTaxCode = ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(
                    session,
                    result.productOptionToken,
                )

                if (dbProductOptionAvalaraTaxCode == null) {
                    productOptionTaxCodeFactory.create(
                        session = session,
                        productOptionToken = result.productOptionToken,
                        avalaraTaxCode = result.avalaraTaxCode,
                        source = SOURCE,
                        batchId = batchId,
                    )
                    created++
                } else {
                    dbProductOptionAvalaraTaxCode.setAvalaraTaxCode(result.avalaraTaxCode, SOURCE, batchId)
                    session.update(dbProductOptionAvalaraTaxCode)
                    updated++
                }
            }
        }

        logger.info(
            "AMTCC product option results persisted",
            mapOf(
                "batchId" to batchId,
                "created" to created,
                "updated" to updated,
                "skipped" to skipped,
            ),
        )

        return ProductOptionPersistResult(
            created = created,
            updated = updated,
            skipped = skipped,
        )
    }

    fun persistCategoryResults(
        validResults: List<CategoryValidationOutcome.Valid>,
        batchId: String,
    ): CategoryPersistResult {
        var created = 0
        var updated = 0
        var skipped = 0

        for (result in validResults) {
            transactor.callPrimary { session ->
                if (!TaxonomyTypeQueries.existsNonDeletedWithToken(session, result.taxonomyTypeToken)) {
                    logger.warn(
                        "AMTCC persist: no taxonomy type found, skipping",
                        mapOf("taxonomyTypeToken" to result.taxonomyTypeToken.id),
                    )
                    skipped++
                    return@callPrimary
                }

                val existing = TaxonomyTypeAvalaraTaxCodeQueries.findByTaxonomyTypeTokenOrNull(
                    session,
                    result.taxonomyTypeToken,
                )
                if (existing == null) {
                    taxonomyTypeTaxCodeFactory.create(
                        session = session,
                        taxonomyTypeToken = result.taxonomyTypeToken,
                        avalaraTaxCode = result.avalaraTaxCode,
                        isRisky = false,
                    )
                    created++
                } else {
                    existing.updateAvalaraTaxCode(result.avalaraTaxCode)
                    existing.setIsRisky(false)
                    session.update(existing)
                    updated++
                }
            }
        }

        logger.info(
            "AMTCC category results persisted",
            mapOf(
                "batchId" to batchId,
                "created" to created,
                "updated" to updated,
                "skipped" to skipped,
            ),
        )

        return CategoryPersistResult(
            created = created,
            updated = updated,
            skipped = skipped,
        )
    }
}

data class ProductOptionPersistResult(
    val created: Int,
    val updated: Int,
    val skipped: Int,
) {
    val totalProcessed: Int get() = created + updated + skipped
}

data class CategoryPersistResult(
    val created: Int,
    val updated: Int,
    val skipped: Int,
) {
    val totalProcessed: Int get() = created + updated + skipped
}
