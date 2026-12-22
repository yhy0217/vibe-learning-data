package com.faire.catalogs.images

import com.faire.catalogs.images.service.CatalogsImageUpdater
import com.faire.catalogs.images.service.ProductManagerImageManipulatorActor
import com.faire.catalogs.images.service.UpdateImagesJobPreprocessor
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.images.ImageUpdater

internal object CatalogsImagesModule : KAbstractModule() {
    override fun configure() {
        bind<ImageUpdater>().to<CatalogsImageUpdater>()
        bind<ProductManagerImageManipulatorActor>().to<RemoteProductManagerImageManipulatorActor>()

        install(
            AmazonSqsQueueConfig
                .builder<UpdateImagesJob>()
                .queueName("update-images")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<UpdateImagesJobHandler>()
                .jobsPendingPublishPreprocessor<UpdateImagesJobPreprocessor>()
                .consumersPerWorker(3)
                .buildModule(),
        )
    }
}
