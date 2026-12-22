package com.faire.carts.brand_cart_details

import com.faire.backfila.client.BackfillModule
import com.faire.common.DateTimes
import com.faire.core.jobqueue.DeduperJobPreprocessor
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.misk.inject.KAbstractModule
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy
import java.time.Duration

/**
 * Wires up the job queues and tasks for recomputing [DbBrandCartDetails].
 *
 * There are two debounce pipelines — a fast one for retailer-initiated cart edits
 * and a slower one for system-level changes (pricing, promos). Both converge on
 * [DebouncedRecomputeBrandCartDetailsJob] before fanning out to the actual compute step.
 *
 * ```
 *    RETAILER EDITS CART                                 BRAND / PRODUCT CHANGES
 * (insert or update DbCartItem)                         (promo collection events)
 *              |                                                  |
 *              v                                                  v
 * CartItemBrandCartDetailsEventListener       IdentifyBrands/ProductsForRecomputeJobHandler
 *   (detects qty/price/currency change)         (finds affected brand carts in DB)
 *             |                                                  |
 *             |                    if no retailer session        |
 *             | -----------------------------------+             |
 *             |                                    |             |
 *             |  if retailer session               |             |
 *             v                                    v             v
 * RetailerRecomputeBrandCartDetailsJob          SystemRecomputeBrandCartDetailsJob
 *   debounce: 5s                                  debounce: 60s
 *        |                                               |
 *        +---------------------+    +--------------------+
 *                              v    v
 *           DebouncedRecomputeBrandCartDetailsJob
 *             (looks up retailer+brand for each brand cart token)
 *                                |
 *               +----------------+----------------+
 *               v                                 v
 *  RetailerComputeBrandCartDetailsJob   SystemComputeBrandCartDetailsJob
 *   (consumer count: 2)                    (consumer count: 1)
 *         |                                        |
 *         +---------------------+-----------------+
 *                               v
 *       BrandCartDetailsComputer.updateBrandCartDetails()
 *         (produces BrandCartDetailsGraph, persists DbBrandCartDetails)
 * ```
 */
internal object BrandCartDetailsRecomputeModule : KAbstractModule() {
    override fun configure() {
        install(CartItemBrandCartDetailsEventListenerModule)
        install(
            AmazonSqsQueueConfig
                .builder<RetailerRecomputeBrandCartDetailsJob>()
                .queueName("retailer-recompute-brand-cart-details")
                .handlerClass<RetailerRecomputeBrandCartDetailsJobHandler>()
                .defaultConsumerCount(4)
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<RetailerRecomputeBrandCartDetailsJob>>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<SystemRecomputeBrandCartDetailsJob>()
                .queueName("system-recompute-brand-cart-details")
                .handlerClass<SystemRecomputeBrandCartDetailsJobHandler>()
                .defaultConsumerCount(4)
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<SystemRecomputeBrandCartDetailsJob>>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<DebouncedRecomputeBrandCartDetailsJob>()
                .queueName("debounced-recompute-brand-cart-details")
                .handlerClass<DebouncedRecomputeBrandCartDetailsJobHandler>()
                .defaultConsumerCount(4)
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<DebouncedRecomputeBrandCartDetailsJob>>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<IdentifyProductsForBrandCartDetailsRecomputeJob>()
                .queueName("identify-brand-carts-to-recompute-for-products")
                .handlerClass<IdentifyProductsForBrandCartDetailsRecomputeJobHandler>()
                .defaultConsumerCount(4)
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<IdentifyProductsForBrandCartDetailsRecomputeJob>>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<IdentifyBrandsForBrandCartDetailsRecomputeJob>()
                .queueName("identify-brand-carts-to-recompute-for-brands")
                .handlerClass<IdentifyBrandsForBrandCartDetailsRecomputeJobHandler>()
                .defaultConsumerCount(4)
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<IdentifyBrandsForBrandCartDetailsRecomputeJob>>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<RetailerComputeBrandCartDetailsJob>()
                .queueName("compute-brand-cart-details")
                .defaultConsumerCount(2)
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<RetailerComputeBrandCartDetailsJob>>()
                .handlerClass<ComputeBrandCartDetailsJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<SystemComputeBrandCartDetailsJob>()
                .queueName("system-compute-brand-cart-details")
                .defaultConsumerCount(1)
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<SystemComputeBrandCartDetailsJob>>()
                .handlerClass<ComputeBrandCartDetailsJobHandler>()
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<DailyRefreshBrandCartDetailsTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .withCronSchedule("0 1 * * *", DateTimes.EASTERN_TIMEZONE) // Runs daily at 1am Eastern
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(7))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )
        install(BackfillModule.create<DailyRefreshBrandCartDetailsTask>())
        install(BackfillModule.create<BackfillTieredPromoBrandCartDetails>())
    }
}
