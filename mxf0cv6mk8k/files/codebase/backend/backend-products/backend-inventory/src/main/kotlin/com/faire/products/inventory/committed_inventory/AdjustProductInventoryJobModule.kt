package com.faire.products.inventory.committed_inventory

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import java.time.Duration

object AdjustProductInventoryJobModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig.builder<AdjustProductInventoryJob>()
                .queueName("adjust-product-inventory")
                .jobPriority(JobPriority.CRITICAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(1))
                .handlerClass<AdjustProductInventoryJobHandler>()
                .defaultConsumerCount(5)
                .buildModule(),
        )
    }
}
