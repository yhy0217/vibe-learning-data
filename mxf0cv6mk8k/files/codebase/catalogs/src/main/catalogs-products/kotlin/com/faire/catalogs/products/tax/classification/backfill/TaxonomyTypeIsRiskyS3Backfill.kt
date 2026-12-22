package com.faire.catalogs.products.tax.classification.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.NoParameters
import app.cash.backfila.client.PrepareBackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.backfila.client.S3FileLinesBackfill
import com.faire.catalogs.persistence.tax.queries.TaxonomyTypeAvalaraTaxCodeQueries
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toTokenOrNull
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXES)

@MovedFrom("com.faire.catalogs.products.tax.classification.TaxonomyTypeIsRiskyS3Backfill")
@TagProductArea(ProductArea.TAXES)
@Singleton
internal class TaxonomyTypeIsRiskyS3Backfill @Inject constructor(
    private val env: Env,
    private val transactor: Transactor,
) : S3FileLinesBackfill() {

    override val staticPrefix: String = "taxonomy_type_is_risky.csv"

    override fun getBucket(config: PrepareBackfillConfig<NoParameters>): String {
        return S3Buckets.getTempEngineeringBucket(env)
    }

    override fun runOne(record: String, config: BackfillConfig<NoParameters>) {
        val parts = record.trim().split(",")
        if (parts.size < 2) {
            logger.warn(
                "TaxonomyTypeIsRiskyS3Backfill: expected 2 columns, skipping",
                mapOf("record" to record.trim()),
            )
            return
        }

        val token = parts[0].trim().toTokenOrNull<TAXONOMY_TYPE>()
        if (token == null) {
            logger.warn(
                "TaxonomyTypeIsRiskyS3Backfill: invalid token, skipping",
                mapOf("record" to record.trim()),
            )
            return
        }

        val isRisky = parts[1].trim().lowercase().toBooleanStrictOrNull()
        if (isRisky == null) {
            logger.warn(
                "TaxonomyTypeIsRiskyS3Backfill: invalid isRisky value, skipping",
                mapOf("taxonomyTypeToken" to token.id, "value" to parts[1].trim()),
            )
            return
        }

        if (config.dryRun) {
            val exists = transactor.callReplicaReadOnly { session ->
                TaxonomyTypeAvalaraTaxCodeQueries.findByTaxonomyTypeTokenOrNull(session, token) != null
            }
            logger.info(
                "Dry run: would set isRisky=$isRisky",
                mapOf("taxonomyTypeToken" to token.id, "exists" to exists),
            )
            return
        }

        transactor.callPrimary { session ->
            val existing = TaxonomyTypeAvalaraTaxCodeQueries.findByTaxonomyTypeTokenOrNull(session, token)
            if (existing == null) {
                logger.warn(
                    "TaxonomyTypeIsRiskyS3Backfill: no tax code row found, skipping",
                    mapOf("taxonomyTypeToken" to token.id),
                )
                return@callPrimary
            }
            existing.setIsRisky(isRisky)
            session.update(existing)
            logger.info(
                "TaxonomyTypeIsRiskyS3Backfill: updated isRisky",
                mapOf("taxonomyTypeToken" to token.id, "isRisky" to isRisky),
            )
        }
    }
}
