package com.faire.shipping

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.jobs.ups.QueueUpsCustomSolutionInputShipmentsJob
import com.faire.shipments.jobs.ups.QueueUpsCustomSolutionInputShipmentsJobHandler
import com.faire.shipments.jobs.ups.UpsFetchLeadTrackingNumSftpCsvJob
import com.faire.shipments.jobs.ups.UpsFetchLeadTrackingNumSftpCsvJobHandler
import com.faire.shipments.jobs.ups.UpsLeadTnPersistShipmentFamilyJob
import com.faire.shipments.jobs.ups.UpsLeadTnPersistShipmentFamilyJobHandler

object ShippingUpsLeadTnJobsModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig.builder<UpsLeadTnPersistShipmentFamilyJob>()
                .queueName("ups-leadtn-persist-shipment-family")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<UpsLeadTnPersistShipmentFamilyJobHandler>()
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<QueueUpsCustomSolutionInputShipmentsJob>()
                .queueName("ups-queue-custom-solution-input-shipments")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<QueueUpsCustomSolutionInputShipmentsJobHandler>()
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<UpsFetchLeadTrackingNumSftpCsvJob>()
                .queueName("ups-fetch-lead-tracking-num-sftp-csv")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<UpsFetchLeadTrackingNumSftpCsvJobHandler>()
                .maxAttempts(3)
                .buildModule(),
        )
    }
}
