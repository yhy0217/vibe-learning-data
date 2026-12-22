package com.faire.vendor.shipbob.jobs

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedEventJob
import com.faire.shipping.fulfillment.jobs.ShipbobReconcileStuckOrderJob
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentEventJob
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentPushJob
import com.faire.vendor.shipbob.push.ShipbobShipmentPushJobHandler
import java.time.Duration

internal object ShipbobJobsModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig.Companion.builder<ShipbobOrderShippedEventJob>()
                .queueName("process-shipbob-order-shipped-events")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ShipbobOrderShippedEventJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.Companion.builder<ShipbobShipmentEventJob>()
                .queueName("process-shipbob-shipment-events")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ShipbobShipmentEventJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.Companion.builder<ShipbobShipmentPushJob>()
                .queueName("push-shipbob-shipments")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ShipbobShipmentPushJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.Companion.builder<ShipbobReconcileStuckOrderJob>()
                .queueName("reconcile-stuck-shipbob-orders")
                .jobPriority(JobPriority.LOW)
                .handlerClass<ShipbobReconcileStuckOrderJobHandler>()
                .messageRetentionPeriod(Duration.ofDays(2))
                .buildModule(),
        )
    }
}
