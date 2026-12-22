package com.faire.catalogs.products.fulfillment

import com.faire.catalogs.persistence.fulfillment.jobs.ResetFbfOffboardedBrandOptionsJob
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule

internal object ResetFbfOffboardedBrandOptionsJobModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<ResetFbfOffboardedBrandOptionsJob>()
                .queueName("reset-fbf-offboarded-brand-options")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ResetFbfOffboardedBrandOptionsJobHandler>()
                .buildModule(),
        )
    }
}
