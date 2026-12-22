package com.faire.catalogs.units_sold_sync

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule

internal object ProductOptionUnitsSoldSyncModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<ProductOptionUnitsSoldSyncUpsertJob>()
                .queueName("product-option-units-sold-sync-upsert")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ProductOptionUnitsSoldSyncUpsertJobHandler>()
                .consumersPerWorker(3)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<ProductOptionUnitsSoldSyncDeleteJob>()
                .queueName("product-option-units-sold-sync-delete")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ProductOptionUnitsSoldSyncDeleteJobHandler>()
                .buildModule(),
        )
    }
}
