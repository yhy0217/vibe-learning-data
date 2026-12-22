package com.faire.shop_integration.faire.brand.sync.product

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductJob
import com.faire.shop_integration.faire.brand.product_match.RepublishIncidentUnlistedProductJobHandler

internal class BrandProductStatusSyncModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<FaireBrandProductDeletedJobHandler.Job>()
                .queueName("faire-brand-product-deleted")
                .handlerClass<FaireBrandProductDeletedJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(3)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RepublishIncidentUnlistedProductJob>()
                .queueName("republish-incident-unlisted-product-job")
                .handlerClass<RepublishIncidentUnlistedProductJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .defaultConsumerCount(5)
                .buildModule(),
        )
    }
}
