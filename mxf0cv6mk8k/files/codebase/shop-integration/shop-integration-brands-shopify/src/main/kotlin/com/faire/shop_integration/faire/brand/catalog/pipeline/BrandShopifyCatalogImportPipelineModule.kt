package com.faire.shop_integration.faire.brand.catalog.pipeline

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule

internal class BrandShopifyCatalogImportPipelineModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<BrandShopifyCatalogImportPullProductsJob>()
                .queueName("brand-shopify-catalog-import-pull-products")
                .handlerClass<BrandShopifyCatalogImportPullProductsJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(10)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<BrandShopifyCatalogImportLinkBySkuJob>()
                .queueName("brand-shopify-catalog-import-link-by-sku")
                .handlerClass<BrandShopifyCatalogImportLinkBySkuJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(10)
                .buildModule(),
        )
    }
}
