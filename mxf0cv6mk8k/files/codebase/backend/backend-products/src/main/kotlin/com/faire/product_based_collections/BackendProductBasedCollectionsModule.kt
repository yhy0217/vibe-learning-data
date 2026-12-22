package com.faire.product_based_collections

import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.jobqueue.DeduperJobPreprocessor
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductLifecycleStateChangeListener
import com.faire.webserver.JerseyResourceModule

internal object BackendProductBasedCollectionsModule : KAbstractModule() {
    override fun configure() {
        bind<BrandProductBasedCollectionCRUDService>().to<RealBrandProductBasedCollectionCRUDService>()
        install(BrandPublishedProductBasedCollectionAccessorModule)
        bind<RetailerProductBasedCollectionReadService>().to<RetailerProductBasedCollectionTileService>()
        bind<ProductBasedCollectionPromoProgressChecker>().to<RealProductBasedCollectionPromoProgressChecker>()
        install(CreateProductBasedCollectionModule)

        bindSet<ProductLifecycleStateChangeListener> {
            to<SyncProductBasedCollectionStateLifecycleStateChangeListener>()
        }

        install(
            object : JerseyResourceModule() {
                override fun configure() {
                    bindResource<ProductBasedCollectionApi>()
                }
            },
        )

        install(BatchEventConsumerModule.create<DisplayProductIdProductCreationEventConsumer>())

        install(NewProductBasedCollectionInsightQueueModule)

        install(
            AmazonSqsQueueConfig
                .builder<SyncProductBasedCollectionJob>()
                .queueName("sync-product-based-collection-items")
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<SyncProductBasedCollectionJob>>()
                .handlerClass<SyncProductBasedCollectionJobHandler>()
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<DisplayProductIdProductCreationJob>()
                .queueName("display-productId-product-creation-job")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<DisplayProductIdProductCreationJobHandler>()
                .defaultConsumerCount(5)
                .buildModule(),
        )
    }
}
