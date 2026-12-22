package com.faire.shipping

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipping.pickups.jobs.CancelPickupsForCancelledShipmentsJob
import com.faire.shipping.pickups.jobs.CancelPickupsForCancelledShipmentsJobHandler

object ShippingPickupJobsModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig.builder<CancelPickupsForCancelledShipmentsJob>()
                .queueName("shipping-cancel-pickups-for-cancelled-shipments")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<CancelPickupsForCancelledShipmentsJobHandler>()
                .maxAttempts(3)
                .buildModule(),
        )
    }
}
