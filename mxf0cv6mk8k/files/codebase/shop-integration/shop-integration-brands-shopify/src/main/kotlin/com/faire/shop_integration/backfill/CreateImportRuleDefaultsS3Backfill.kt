package com.faire.shop_integration.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.common.NotifyAfter
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.Transactor
import com.faire.shop_integration.backfill.ImportRulesBackfillRowMetric.Backfill
import com.faire.shop_integration.backfill.ImportRulesBackfillRowMetric.Outcome
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRulesService
import com.faire.shop_integration.link.brand.BrandLinkQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PREFERENCES)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
@NotifyAfter("2026-12-16")
internal class CreateImportRuleDefaultsS3Backfill @Inject constructor(
    private val env: Env,
    private val transactor: Transactor,
    private val importRulesService: ImportRulesService,
) : S3DatasourceBackfill<String, CreateImportRuleDefaultsS3Backfill.Parameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String =
        S3Buckets.getTempEngineeringBucket(env)

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String =
        config.parameters.csvFileName

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        ImportRulesBackfillBatch.process(records, Backfill.CREATE_DEFAULTS, config.dryRun) { record ->
            ImportRulesCsvReader.parseBrandToken(record)?.let { createDefaults(it, config.dryRun) } ?: Outcome.SKIPPED
        }
    }

    private fun createDefaults(brandToken: Token<BRAND>, dryRun: Boolean): Outcome {
        return transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
            if (dbBrandLink == null) {
                logger.warn(
                    "CreateImportRuleDefaultsS3Backfill: brand has no active brand link, skipping row",
                    mapOf("brandToken" to brandToken.id),
                )
                return@callPrimary Outcome.SKIPPED
            }
            val missingFields = if (dryRun) {
                importRulesService.findFieldsMissingDefault(session, dbBrandLink.id)
            } else {
                importRulesService.createMissingDefaults(session, dbBrandLink)
            }
            if (missingFields.isEmpty()) Outcome.UNCHANGED else Outcome.CREATED
        }
    }

    data class Parameters(
        @Description("Name of the CSV file in the temp engineering S3 bucket")
        val csvFileName: String,
    )
}
