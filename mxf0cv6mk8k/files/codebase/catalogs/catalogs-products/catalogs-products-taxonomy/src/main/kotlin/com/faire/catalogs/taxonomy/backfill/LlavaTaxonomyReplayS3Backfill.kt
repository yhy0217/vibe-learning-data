package com.faire.catalogs.taxonomy.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.NoParameters
import com.faire.backfila.client.MovedFrom
import com.faire.backfila.client.S3FileLinesBackfill
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.queries.isNotDeleted
import com.faire.catalogs.products.taxonomy_predictor.ProductTaxonomyTypePredictionJob
import com.faire.catalogs.taxonomy.metrics.LlavaTaxonomyReplayJobsMetric
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.toTokenOrNull
import com.faire.core.common.NotifyAfter
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXONOMY)

private const val DELIMITER = ","

@MovedFrom("com.faire.catalogs.taxonomy.LlavaTaxonomyReplayS3Backfill")
@TagProductArea(ProductArea.TAXONOMY)
@Singleton
@NotifyAfter("2026-12-23")
internal class LlavaTaxonomyReplayS3Backfill @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) : S3FileLinesBackfill() {
    override val staticPrefix = FILE_NAME

    override fun runBatch(records: List<String>, config: BackfillConfig<NoParameters>) {
        val tokens = records.mapNotNullToSet { parseProductToken(it) }
        if (tokens.isEmpty()) {
            return
        }

        val existingTokens = transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbCatalogProductTable) { product ->
                addIn(product.token, tokens)
                isNotDeleted(product)
                project(product.token)
            }.set()
        }

        (tokens - existingTokens).forEach {
            logger.warn("Skipping ${it.id}: product does not exist or is soft deleted")
        }
        if (existingTokens.isEmpty()) {
            return
        }

        val jobs = existingTokens.map { token ->
            ProductTaxonomyTypePredictionJob(
                productToken = token,
                source = REPLAY_SOURCE,
                overrideExistingTaxonomyType = false,
            )
        }
        if (!config.dryRun) {
            jobPublisher.publishInBatch(jobs)
        }
        LlavaTaxonomyReplayJobsMetric.record(
            jobs.size,
            LlavaTaxonomyReplayJobsMetric.Labels.DRY_RUN withValue config.dryRun,
        )
    }

    private fun parseProductToken(record: String): Token<PRODUCT>? {
        if (record.isBlank()) {
            return null
        }
        val token = record.split(DELIMITER).first().trim().toTokenOrNull<PRODUCT>()
        if (token == null) {
            logger.warn("Skipping line with an invalid product token: $record")
        }
        return token
    }

    companion object {
        const val FILE_NAME = "llava_taxonomy_replay_product_tokens.csv"

        private val REPLAY_SOURCE = ProductCreationSource(
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = null,
            createdWith = Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS,
        )
    }
}
