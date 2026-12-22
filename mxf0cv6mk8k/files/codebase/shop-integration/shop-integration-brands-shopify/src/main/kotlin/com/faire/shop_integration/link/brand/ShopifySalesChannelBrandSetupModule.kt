package com.faire.shop_integration.link.brand

import com.faire.core.executors.FaireExecutors
import com.faire.core.jobqueue.BackgroundLockRefresher
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import java.util.concurrent.ScheduledExecutorService

internal class ShopifySalesChannelBrandSetupModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<ShopifySalesChannelBrandSetupJob>()
                .queueName("shopify-sales-channel-brand-setup")
                .handlerClass<ShopifySalesChannelBrandSetupJobHandler>()
                .maxAttempts(7)
                .defaultConsumerCount(5)
                .buildModule(),
        )
    }

    @Provides
    @BackgroundLockRefresher.ForBackgroundLockRefresh
    internal fun providesScheduledExecutorServiceForBackgroundLockRefresh(
        faireExecutors: FaireExecutors,
    ): ScheduledExecutorService {
        // Using a single thread because only the ShopifySalesChannelBrandSetupJob uses lock refreshing in background,
        // if other jobs need it in the future we can increase the thread pool size.
        return faireExecutors.newSingleThreadScheduledExecutor(
            executorServiceName = "shop-integration-background-lock-refresh",
        )
    }
}
