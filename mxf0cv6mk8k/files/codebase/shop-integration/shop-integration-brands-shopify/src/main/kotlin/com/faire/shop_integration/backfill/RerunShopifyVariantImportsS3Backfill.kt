package com.faire.shop_integration.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.common.NotifyAfter
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shop_integration.backfill.RerunShopifyVariantImportsCsvReader.VariantImportRow
import com.faire.shop_integration.faire.brand.sync.variant_import.TriggerBrandPosProductOptionImportJob
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
@NotifyAfter("2027-01-31")
internal class RerunShopifyVariantImportsS3Backfill @Inject constructor(
    private val env: Env,
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) : S3DatasourceBackfill<String, RerunShopifyVariantImportsS3Backfill.Parameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String =
        S3Buckets.getTempEngineeringBucket(env)

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String =
        config.parameters.csvFileName

    override fun validate(config: PrepareBackfillConfig<Parameters>) {
        require(config.parameters.csvFileName.isNotBlank()) { "csvFileName must not be blank" }
    }

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        val rows = records
            .filterNot { RerunShopifyVariantImportsCsvReader.isHeaderLine(it) }
            .mapNotNullToSet { RerunShopifyVariantImportsCsvReader.parseRow(it) }
        if (rows.isEmpty()) return

        val jobs = transactor.callReplicaReadOnly { session -> buildTriggerJobs(session, rows) }
        for (job in jobs) {
            logger.info(
                if (config.dryRun) {
                    "RerunShopifyVariantImportsS3Backfill dry run: would publish TriggerBrandPosProductOptionImportJob"
                } else {
                    "RerunShopifyVariantImportsS3Backfill: publishing TriggerBrandPosProductOptionImportJob"
                },
                CustomLogDetails.metadata("brandLinkToken" to job.brandLinkToken.id, "posProductId" to job.posProductId.id),
            )
        }
        if (!config.dryRun && jobs.isNotEmpty()) {
            jobPublisher.publishInBatch(jobs)
        }
    }

    private fun buildTriggerJobs(
        session: ReadSession,
        rows: Set<VariantImportRow>,
    ): List<TriggerBrandPosProductOptionImportJob> {
        val jobs = mutableListOf<TriggerBrandPosProductOptionImportJob>()
        for (brandLinkGroup in rows.groupBy { it.brandLinkToken }) {
            val brandLinkToken = brandLinkGroup.key
            val brandLinkRows = brandLinkGroup.value
            val dbBrandLink = BrandLinkQueries.findByTokenOrNull(session, brandLinkToken)
            if (dbBrandLink == null || !dbBrandLink.isActive()) {
                logger.warn(
                    "RerunShopifyVariantImportsS3Backfill: skipping rows for a missing or inactive brand link",
                    CustomLogDetails.metadata("brandLinkToken" to brandLinkToken.id, "rowCount" to brandLinkRows.size),
                )
                continue
            }

            val requestedIds = brandLinkRows.mapToSet { it.posProductId }
            val liveIds = session.createYawnProjectedCriteria(DbPosProductTable) { posProducts ->
                addIn(posProducts.id, requestedIds)
                addEq(posProducts.pos_link_id, dbBrandLink.pos_link.id)
                addEq(posProducts.deleted, false)
                project(posProducts.id)
            }.set()
            for (skippedId in requestedIds - liveIds) {
                logger.warn(
                    "RerunShopifyVariantImportsS3Backfill: skipping a POS product that is deleted or not on the brand link",
                    CustomLogDetails.metadata("brandLinkToken" to brandLinkToken.id, "posProductId" to skippedId.id),
                )
            }
            for (posProductId in liveIds) {
                jobs.add(TriggerBrandPosProductOptionImportJob(posProductId = posProductId, brandLinkToken = brandLinkToken))
            }
        }
        return jobs
    }

    data class Parameters(
        @Description(
            "Name of the CSV file in the temp engineering S3 bucket. " +
                "Columns: brand_link_token,pos_product_id (pos_products.id)",
        )
        val csvFileName: String,
    )
}
