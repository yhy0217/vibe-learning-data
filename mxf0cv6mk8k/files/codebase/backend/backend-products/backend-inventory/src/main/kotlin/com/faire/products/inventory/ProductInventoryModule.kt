// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.backfila.client.BackfillModule
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.inventory.committed_inventory.BackendInventoryModule

object ProductInventoryModule : KAbstractModule() {
    override fun configure() {
        install(InventoryQuantityAdaptersModule)
        install(BackendInventoryModule)
        install(BackendInventoryRouterModule)

        install(ProductOptionAvailableInventoryFetcherModule)
        install(InventoryOnHandFetcherModule)

        install(ProductInventoryFetcherModule)
        install(BackfillModule.create<BackfillInventoryLocationOnFinishedBrandOrders>())
        install(S3DatasourceBackfillModule.create<RecomputeCombinedOptionInventoryS3Backfill>())
        install(BatchEventConsumerModule.create<FulfilledByFaireEnrollmentMultiLocationMoveScheduler>())
        install(
            AmazonSqsQueueConfig.builder<MoveFulfilledByFaireBrandToMultiLocationJob>()
                .queueName("move-fbf-brand-to-multi-location")
                .jobPriority(JobPriority.LOW)
                .handlerClass<MoveFulfilledByFaireBrandToMultiLocationJobHandler>()
                .buildModule(),
        )
    }
}
