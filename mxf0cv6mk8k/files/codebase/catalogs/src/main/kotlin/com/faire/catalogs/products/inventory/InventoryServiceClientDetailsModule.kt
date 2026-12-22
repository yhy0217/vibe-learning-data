package com.faire.catalogs.products.inventory

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import java.time.Duration

object InventoryServiceClientDetailsModule : KAbstractModule() {
    override fun configure() {
        install(InventoryQuantityAdaptersModule)
        install(
            AmazonSqsQueueConfig.builder<ResetProductInventoryJob>()
                .queueName("reset-product-inventory")
                .jobPriority(JobPriority.CRITICAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(1))
                .handlerClass<ResetProductInventoryJobHandler>()
                .buildModule(),
        )
    }
}
