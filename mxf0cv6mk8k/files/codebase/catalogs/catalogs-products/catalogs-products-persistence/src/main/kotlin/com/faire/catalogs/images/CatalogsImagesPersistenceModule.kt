package com.faire.catalogs.images

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.misk.inject.KAbstractModule

internal object CatalogsImagesPersistenceModule : KAbstractModule() {
    override fun configure() {
        install(
            AmazonSqsQueueConfig
                .builder<UpdateProductImageTagsJob>()
                .queueName("set-default-product-image-tags")
                .consumersPerWorker(1)
                .handlerClass<UpdateProductImageTagsJobHandler>()
                .buildModule(),
        )
    }
}
