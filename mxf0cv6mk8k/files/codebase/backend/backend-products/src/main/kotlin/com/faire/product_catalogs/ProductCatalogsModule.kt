package com.faire.product_catalogs

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductLifecycleStateChangeListener
import com.faire.webserver.JerseyResourceModule

internal object ProductCatalogsModule : KAbstractModule() {
    override fun configure() {
        install(object : JerseyResourceModule() {
            override fun configure() {
                bindResource<ProductCatalogApi>()
            }
        })

        bindSet<ProductLifecycleStateChangeListener> {
            to<CleanUpCatalogsOnDeletedProductLifecycleStateChangeListener>()
        }

        install(
            AmazonSqsQueueConfig
                .builder<CleanUpCatalogsOnDeletedProductJob>()
                .queueName("clean-up-catalogs-on-deleted-product")
                .defaultConsumerCount(5)
                .jobsPendingPublishPreprocessor<CleanUpCatalogsOnDeletedProductJobPreprocessor>()
                .handlerClass<CleanUpCatalogsOnDeletedProductJobHandler>()
                .buildModule(),
        )
    }
}
