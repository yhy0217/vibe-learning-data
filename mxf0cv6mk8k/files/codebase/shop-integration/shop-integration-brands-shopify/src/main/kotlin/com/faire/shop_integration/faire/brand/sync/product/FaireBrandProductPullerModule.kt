package com.faire.shop_integration.faire.brand.sync.product

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shop_integration.faire.BrandFaireInternalClient
import com.google.inject.Provides
import jakarta.inject.Named
import jakarta.inject.Singleton

internal class FaireBrandProductPullerModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<FaireBrandProductPullerJob>()
                .queueName("faire-brand-product-puller-job")
                .handlerClass<FaireBrandProductPullerJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(45) // be careful about scaling the Faire side to avoid overwhelming backend
                .maxAttempts(3)
                .buildModule(),
        )
    }

    @Provides
    @Singleton
    @Named("faireBrandProductPullerPageSize")
    fun faireBrandProductPullerPageSize(): Long = BrandFaireInternalClient.DEFAULT_PAGE_SIZE
}
