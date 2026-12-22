package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.jobs.SyncInventoryLocationsToDefaultShippingOriginJob
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule

internal object SyncInventoryLocationsToDefaultShippingOriginJobModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<SyncInventoryLocationsToDefaultShippingOriginJob>()
                .queueName("sync-locations-to-default-origin")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<SyncInventoryLocationsToDefaultShippingOriginJobHandler>()
                .buildModule(),
        )
    }
}
