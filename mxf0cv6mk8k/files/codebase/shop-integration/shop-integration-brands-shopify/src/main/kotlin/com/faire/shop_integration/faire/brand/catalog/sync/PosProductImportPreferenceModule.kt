package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule
import java.time.Duration

internal class PosProductImportPreferenceModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<ProductsToImportForSalesChannelV2Action>())

        install(
            AmazonSqsQueueConfig
                .builder<RemoveFaireSalesChannelsForShopifyProductsJob>()
                .queueName("remove-sales-channels-for-shopify-products-job")
                .handlerClass<RemoveFaireSalesChannelsForShopifyProductsJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .maxAttempts(3)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RemoveFaireSalesChannelForShopifyProductChunkJob>()
                .queueName("remove-sales-channel-shopify-product-chunk-job")
                .handlerClass<RemoveFaireSalesChannelForShopifyProductChunkJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .maxAttempts(3)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<MarkUnmatchedPosProductsAsDoNotImportJob>()
                .queueName("mark-unmatched-pos-products-as-do-not-import-job")
                .handlerClass<MarkUnmatchedPosProductsAsDoNotImportJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .maxAttempts(3)
                .defaultConsumerCount(5)
                .buildModule(),
        )
    }
}
