package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.jobs.BulkOnHandInventoryUpdateJob
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule

internal object BulkOnHandInventoryUpdateJobModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<BulkOnHandInventoryUpdateJob>()
                .queueName("inventory-bulk-on-hand-update")
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .defaultConsumerCount(5)
                .handlerClass<BulkOnHandInventoryUpdateJobHandler>()
                .buildModule(),
        )
    }
}
