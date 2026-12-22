package com.faire.shipping.backfills.easypost_rates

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
import com.faire.core.vendor.amazon.s3.S3Client
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
@NotifyAfter("2027-01-31")
internal class BoEasyPostRatesBackfill @Inject constructor(
    private val env: Env,
    private val gson: Gson,
    private val processor: BoEasyPostRateProcessor,
    private val s3Client: S3Client,
) : S3DatasourceBackfill<String, BoEasyPostRatesBackfill.Parameters>() {
    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String {
        return S3Buckets.getTempEngineeringBucket(env)
    }

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String {
        return BoEasyPostRatesS3Layout.inputPrefix(config.parameters.modelRun)
    }

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        if (config.dryRun) {
            for (record in records) {
                processor.validate(gson.fromJson(record, BoEasyPostRateRequestRow::class.java))
            }
            return
        }

        val bucket = S3Buckets.getTempEngineeringBucket(env)
        val partition = BoEasyPostRatePartition.load(
            gson = gson,
            processor = processor,
            s3Client = s3Client,
            bucket = bucket,
            outputKey = BoEasyPostRatesS3Layout.outputKey(
                modelRun = config.parameters.modelRun,
                partitionName = config.partitionName,
            ),
        )
        for (record in records) { partition.quoteIfNeeded(record) }
        partition.writeIfChanged()
    }

    data class Parameters(
        @Description(
            "Snake-case identifier for this BO model run. Reads " +
                "easypost_rates_for_bo_model/<modelRun>/input/ and writes the sibling output/ " +
                "prefix. Existing ok and skipped rows are not quoted again; missing and " +
                "retryable error rows are quoted.",
        )
        val modelRun: String = "",
    )
}

internal object BoEasyPostRatesS3Layout {
    fun inputPrefix(modelRun: String): String = "$BASE_PREFIX/${validated(modelRun)}/input/"

    fun outputKey(modelRun: String, partitionName: String): String {
        return "$BASE_PREFIX/${validated(modelRun)}/output/${validatedPartitionName(partitionName)}"
    }

    private fun validated(modelRun: String): String {
        val normalized = modelRun.trim()
        require(normalized.matches(MODEL_RUN_PATTERN)) {
            "modelRun must contain only lowercase letters, numbers, underscores, or hyphens"
        }
        return normalized
    }

    private fun validatedPartitionName(partitionName: String): String {
        val normalized = partitionName.trim().removePrefix("/")
        require(normalized.isNotBlank() && normalized.split("/").none { it == ".." }) {
            "partitionName must be a non-empty relative S3 object key"
        }
        return normalized
    }

    private const val BASE_PREFIX = "easypost_rates_for_bo_model"
    private val MODEL_RUN_PATTERN = Regex("[a-z0-9][a-z0-9_-]*")
}
