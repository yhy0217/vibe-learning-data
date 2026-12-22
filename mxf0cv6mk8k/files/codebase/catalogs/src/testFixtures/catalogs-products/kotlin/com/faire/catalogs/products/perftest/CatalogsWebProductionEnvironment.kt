package com.faire.catalogs.products.perftest

import com.faire.catalogs.CatalogsModule
import com.faire.catalogs.settings.CatalogsPersistenceSettings.CATALOGS_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW
import com.faire.common.TestRandoms
import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumerTester
import com.faire.core.jobqueue.amazonsqs.InMemoryAmazonSqs
import com.faire.product.BrandFacingProductSearchSettings
import com.faire.product.BrandFacingProductSearchSettings.BRAND_FACING_PRODUCT_SEARCH_SHADOW_COMPARE_SAMPLE_PERCENTAGE
import com.faire.settings.JobSettings
import com.faire.settings.SettingsMutator
import com.faire.settings.types.DurationValue
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import kotlin.time.Duration.Companion.milliseconds

private val PROD_PARENT_THROTTLE_WINDOW = DurationValue.ofMillis(300)

private val SIMULATED_SEND_BATCH_LATENCY = Duration.ofMillis(20)

private val SIMULATED_BULK_LATENCY = 7.milliseconds

/**
 * Sets up the harness the way catalogs-web runs in production: SQS queues exist and every `sendMessageBatch` call
 * takes [SIMULATED_SEND_BATCH_LATENCY], every Elasticsearch bulk request takes [SIMULATED_BULK_LATENCY], settings
 * resolve for the catalogs app, and the settings every harness test depends on use their production values.
 */
@Singleton
class CatalogsWebProductionEnvironment @Inject internal constructor(
    private val consumerTester: AmazonSqsConsumerTester,
    private val inMemoryAmazonSqs: InMemoryAmazonSqs,
    private val inMemoryElasticsearch: InMemoryElasticsearch,
    private val settingsMutator: SettingsMutator,
    private val productionSettingWriter: ProductionSettingWriter,
    private val configVars: ConfigVars,
    private val randoms: TestRandoms,
) {
    fun apply() {
        consumerTester.createQueues()
        inMemoryAmazonSqs.sendBatchDelay = SIMULATED_SEND_BATCH_LATENCY
        inMemoryElasticsearch.bulkDelay = SIMULATED_BULK_LATENCY
        settingsMutator.writeSingleValue(CATALOGS_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW, PROD_PARENT_THROTTLE_WINDOW)
        configVars.overrideConfigValue(CoreConfigKey.APP_NAME, CatalogsModule.CATALOGS_APP_NAME)
        productionSettingWriter.write(JobSettings.SQS_PUBLISH_MAX_PARALLEL_BATCHES)
        productionSettingWriter.writeAll(BrandFacingProductSearchSettings)
        pinToMajorityPath()
    }

    /**
     * Production picks some paths per write: the search index shadow comparison and dual-write parity checks. This
     * pins each to one path, so every run measures the same work: no shadow comparison (99% of writes) and no parity
     * check (95% of writes).
     */
    private fun pinToMajorityPath() {
        settingsMutator.writeSingleValue(BRAND_FACING_PRODUCT_SEARCH_SHADOW_COMPARE_SAMPLE_PERCENTAGE, 0)
        randoms.setBiasedCoinResult(false)
    }
}
