package com.faire.shipments.modules

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.jobs.ups.PrepareUpsLeadTrackingNumRequestJob
import com.faire.shipments.jobs.ups.PrepareUpsLeadTrackingNumRequestJobHandler

object ShippingMigratingJobsModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig.builder<PrepareUpsLeadTrackingNumRequestJob>()
                .queueName("prepare-ups-lead-tracking-num-request")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<PrepareUpsLeadTrackingNumRequestJobHandler>()
                .maxAttempts(3)
                .buildModule(),
        )
    }
}
