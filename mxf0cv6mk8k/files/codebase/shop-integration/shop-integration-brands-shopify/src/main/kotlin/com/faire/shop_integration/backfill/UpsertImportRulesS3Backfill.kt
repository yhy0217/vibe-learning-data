package com.faire.shop_integration.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.core.common.NotifyAfter
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.Transactor
import com.faire.shop_integration.backfill.ImportRulesBackfillRowMetric.Backfill
import com.faire.shop_integration.backfill.ImportRulesBackfillRowMetric.Outcome
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleUpsertOutcome
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleUpserter
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
@NotifyAfter("2026-12-16")
internal class UpsertImportRulesS3Backfill @Inject constructor(
    private val env: Env,
    private val transactor: Transactor,
    private val importRuleUpserter: ImportRuleUpserter,
) : S3DatasourceBackfill<String, UpsertImportRulesS3Backfill.Parameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String =
        S3Buckets.getTempEngineeringBucket(env)

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String =
        config.parameters.csvFileName

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        ImportRulesBackfillBatch.process(records, Backfill.UPSERT_RULES, config.dryRun) { record ->
            ImportRulesCsvReader.parseRuleRow(record)
                ?.let { upsert ->
                    transactor.callPrimary { session -> importRuleUpserter.upsert(session, upsert, config.dryRun) }
                }
                ?.toMetricOutcome()
                ?: Outcome.SKIPPED
        }
    }

    private fun ImportRuleUpsertOutcome.toMetricOutcome(): Outcome {
        return when (this) {
            ImportRuleUpsertOutcome.CREATED -> Outcome.CREATED
            ImportRuleUpsertOutcome.UPDATED -> Outcome.UPDATED
            ImportRuleUpsertOutcome.UNCHANGED -> Outcome.UNCHANGED
            ImportRuleUpsertOutcome.SKIPPED -> Outcome.SKIPPED
        }
    }

    data class Parameters(
        @Description("Name of the CSV file in the temp engineering S3 bucket")
        val csvFileName: String,
    )
}
