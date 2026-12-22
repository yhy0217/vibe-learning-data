package com.faire.shipments.modules

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.jobs.ups.UpsUploadLeadTrackingNumSftpCsvJob
import com.faire.shipments.jobs.ups.UpsUploadLeadTrackingNumSftpCsvJobHandler

object ShippingUpsSftpJobsModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig.builder<UpsUploadLeadTrackingNumSftpCsvJob>()
                .queueName("ups-upload-lead-tracking-num-sftp-csv")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<UpsUploadLeadTrackingNumSftpCsvJobHandler>()
                .maxAttempts(3)
                .buildModule(),
        )
    }
}
