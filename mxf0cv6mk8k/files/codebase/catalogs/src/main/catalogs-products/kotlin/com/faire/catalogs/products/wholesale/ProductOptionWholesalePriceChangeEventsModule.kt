package com.faire.catalogs.products.wholesale

import com.faire.catalogs.products.wholesale.jobs.PublishProductOptionWholesalePriceChangedEventJob
import com.faire.core.event.EventPublisherModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.ProductOptionWholesalePriceChangedEvent

internal object ProductOptionWholesalePriceChangeEventsModule : KAbstractModule() {
    override fun configure() {
        install(EventPublisherModule.create<ProductOptionWholesalePriceChangedEvent>())
        install(
            AmazonSqsQueueConfig
                .builder<PublishProductOptionWholesalePriceChangedEventJob>()
                .queueName("publish-product-option-wholesale-price-change")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<PublishProductOptionWholesalePriceChangedEventJobHandler>()
                .buildModule(),
        )
    }
}
