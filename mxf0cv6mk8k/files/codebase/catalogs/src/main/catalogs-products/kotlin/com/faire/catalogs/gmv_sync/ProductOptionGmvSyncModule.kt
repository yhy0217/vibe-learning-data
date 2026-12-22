package com.faire.catalogs.gmv_sync

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule

internal object ProductOptionGmvSyncModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<ProductOptionGmvSyncUpsertJob>()
                .queueName("product-option-gmv-sync-upsert")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ProductOptionGmvSyncUpsertJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<ProductOptionGmvSyncDeleteJob>()
                .queueName("product-option-gmv-sync-delete")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ProductOptionGmvSyncDeleteJobHandler>()
                .buildModule(),
        )
    }
}
