package com.faire.catalogs.products.tax.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.NoParameters
import app.cash.backfila.client.PrepareBackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.backfila.client.S3FileLinesBackfill
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.tax.service.CategoryToTaxCodeMappingCsvParser
import com.faire.catalogs.persistence.tax.service.CategoryToTaxCodeMappingPersister
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXES)

/**
 * Reads category-to-tax-code CSV from S3 and creates/updates
 * [DbTaxonomyTypeAvalaraTaxCode] row by row.
 * Fixed CSV format (no header): column A = tt_token, column B = taxonomy type name (unused), column C = recommended_avatax_code.
 * Each row is data. Upload to temp engineering bucket as category_to_tax_code_mapping.csv.
 */
@MovedFrom("com.faire.catalogs.products.tax.CategoryToTaxCodeMappingS3Backfill")
@TagProductArea(ProductArea.TAXES)
@Singleton
internal class CategoryToTaxCodeMappingS3Backfill @Inject constructor(
    private val env: Env,
    private val persister: CategoryToTaxCodeMappingPersister,
    private val transactor: Transactor,
) : S3FileLinesBackfill() {

    override val staticPrefix: String = "category_to_tax_code_mapping.csv"

    override fun getBucket(config: PrepareBackfillConfig<NoParameters>): String {
        return S3Buckets.getTempEngineeringBucket(env)
    }

    override fun runOne(record: String, config: BackfillConfig<NoParameters>) {
        val row = CategoryToTaxCodeMappingCsvParser.parseLine(record)
        if (row == null) {
            logger.warn("CategoryToTaxCodeMappingS3Backfill: skipped line: $record")
            return
        }
        if (config.dryRun) {
            val taxonomyExists = transactor.callReplicaReadOnly { session ->
                TaxonomyTypeQueries.getTypeByTokenOrNull(session, row.taxonomyTypeToken) != null
            }
            if (taxonomyExists) {
                logger.info("Dry run: would create/update mapping ${row.taxonomyTypeToken.id} -> ${row.recommendedAvataxCode}")
            } else {
                logger.info("Dry run: would skip (taxonomy not found) ${row.taxonomyTypeToken.id} -> ${row.recommendedAvataxCode}")
            }
            return
        }
        persister.createOrUpdate(row)
    }
}
