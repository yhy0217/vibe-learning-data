package com.faire.product_based_collections

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule

object NewProductBasedCollectionInsightQueueModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<RetailerBrandInsightNewProductBasedCollectionJob>()
                .queueName("new-product-based-collection-insight")
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(5)
                .handlerClass<RetailerBrandInsightNewProductBasedCollectionJobHandler>()
                .buildModule(),
        )
    }
}
