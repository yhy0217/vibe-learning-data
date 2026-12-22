package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.products.inventory_signals.jobs.BrandInventoryAlertDigestJob
import com.faire.catalogs.products.inventory_signals.jobs.MaybeRunBrandInventoryAlertDigestJob
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestScheduler
import com.faire.catalogs.products.inventory_signals.service.InventoryAlertTransitionListener
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowKinesisRecorder
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowRecord
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeOptionInventorySignalsJob
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeOptionInventorySignalsJobHandler
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeProductInventorySignalsJob
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeProductInventorySignalsJobHandler
import com.faire.catalogs.products.inventory_signals.service.MaybeRunBrandInventoryAlertDigestJobHandler
import com.faire.catalogs.products.inventory_signals.service.OptionForecastRefreshedJob
import com.faire.catalogs.products.sync.jobs.RecomputeBrandInventorySignalsJob
import com.faire.catalogs.products.sync.jobs.RecomputeBrandInventorySignalsPageJob
import com.faire.catalogs.products.sync.jobs.RecomputeOptionInventorySignalsJob
import com.faire.catalogs.products.sync.jobs.RecomputeProductInventorySignalsJob
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.jobqueue.DeduperJobPreprocessor
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule

/**
 * Wires the SQS queues for the inventory-signals recompute pipeline (option, product, brand rollups),
 * plus the data-science-published forecast-refresh queue that feeds the option-level debouncer.
 */
internal object RecomputeInventorySignalsJobModule : KAbstractModule() {
    override fun configure() {
        install(
            FirehoseRecorderModule<
                InventoryDaysOfSupplyShadowRecord,
                InventoryDaysOfSupplyShadowKinesisRecorder,
                >(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<MaybeRecomputeOptionInventorySignalsJob>()
                .queueName("maybe-recompute-option-inventory-signals")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<MaybeRecomputeOptionInventorySignalsJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<MaybeRecomputeOptionInventorySignalsJob>>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<MaybeRecomputeProductInventorySignalsJob>()
                .queueName("maybe-recompute-product-inventory-signals")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<MaybeRecomputeProductInventorySignalsJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<MaybeRecomputeProductInventorySignalsJob>>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<RecomputeOptionInventorySignalsJob>()
                .queueName("recompute-option-inventory-signals")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<RecomputeOptionInventorySignalsJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<RecomputeOptionInventorySignalsJob>>()
                .maxAttempts(5)
                .defaultConsumerCount(40)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<RecomputeProductInventorySignalsJob>()
                .queueName("recompute-product-inventory-signals")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<RecomputeProductInventorySignalsJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<RecomputeProductInventorySignalsJob>>()
                .maxAttempts(5)
                .defaultConsumerCount(45)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<RecomputeBrandInventorySignalsJob>()
                .queueName("recompute-brand-inventory-signals")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<RecomputeBrandInventorySignalsJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<RecomputeBrandInventorySignalsJob>>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<RecomputeBrandInventorySignalsPageJob>()
                .queueName("recompute-brand-inventory-signals-page")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<RecomputeBrandInventorySignalsPageJobHandler>()
                .consumersPerWorker(2)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<MaybeRunBrandInventoryAlertDigestJob>()
                .queueName("maybe-run-brand-inventory-alert-digest")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<MaybeRunBrandInventoryAlertDigestJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<MaybeRunBrandInventoryAlertDigestJob>>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<BrandInventoryAlertDigestJob>()
                .queueName("brand-inventory-alert-digest")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<BrandInventoryAlertDigestJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<BrandInventoryAlertDigestJob>>()
                .buildModule(),
        )
        newMultibinder<InventoryAlertTransitionListener>()
            .addBinding()
            .to(BrandInventoryAlertDigestScheduler::class.java)
        // The only queue here without a deduper: its handler publishes into
        // maybe-recompute-option-inventory-signals, so duplicate options collapse in that queue's
        // debounce window rather than needing to be caught on the way in.
        install(
            AmazonSqsQueueConfig
                .builder<OptionForecastRefreshedJob>()
                .queueName("option-forecast-refresh")
                .jobPriority(JobPriority.LOW)
                .handlerClass<OptionForecastRefreshedJobHandler>()
                .buildModule(),
        )
    }
}
