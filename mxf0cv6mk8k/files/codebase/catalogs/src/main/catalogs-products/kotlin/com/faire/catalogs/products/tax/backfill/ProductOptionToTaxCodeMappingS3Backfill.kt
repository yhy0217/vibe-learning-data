package com.faire.catalogs.products.tax.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.NoParameters
import app.cash.backfila.client.PrepareBackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.backfila.client.S3FileLinesBackfill
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.tax.service.ProductOptionToTaxCodeMappingCsvParser
import com.faire.catalogs.persistence.tax.service.ProductOptionToTaxCodeMappingPersister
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
 * Reads product-option-to-tax-code CSV from S3 and creates/updates
 * [DbProductOptionAvalaraTaxCode] row by row.
 * Fixed CSV format (no header): column D = product_option_token, column J = recommended_avatax_code.
 * Each row is data. Upload to temp engineering bucket as product_option_to_tax_code_mapping.csv.
 */
@MovedFrom("com.faire.catalogs.products.tax.ProductOptionToTaxCodeMappingS3Backfill")
@TagProductArea(ProductArea.TAXES)
@Singleton
internal class ProductOptionToTaxCodeMappingS3Backfill @Inject constructor(
    private val env: Env,
    private val persister: ProductOptionToTaxCodeMappingPersister,
    private val transactor: Transactor,
) : S3FileLinesBackfill() {

    override val staticPrefix: String = "product_option_to_tax_code_mapping.csv"

    override fun getBucket(config: PrepareBackfillConfig<NoParameters>): String {
        return S3Buckets.getTempEngineeringBucket(env)
    }

    override fun runOne(record: String, config: BackfillConfig<NoParameters>) {
        val row = ProductOptionToTaxCodeMappingCsvParser.parseLine(record)
        if (row == null) {
            logger.warn("ProductOptionToTaxCodeMappingS3Backfill: skipped line: $record")
            return
        }
        if (config.dryRun) {
            val productOptionExists = transactor.callReplicaReadOnly { session ->
                ProductOptionQueries.findByTokenOrNull(session, row.productOptionToken) != null
            }
            if (productOptionExists) {
                logger.info("Dry run: would create/update mapping ${row.productOptionToken.id} -> ${row.recommendedAvataxCode}")
            } else {
                logger.info("Dry run: would skip (product option not found) ${row.productOptionToken.id} -> ${row.recommendedAvataxCode}")
            }
            return
        }
        persister.createOrUpdate(row)
    }
}
