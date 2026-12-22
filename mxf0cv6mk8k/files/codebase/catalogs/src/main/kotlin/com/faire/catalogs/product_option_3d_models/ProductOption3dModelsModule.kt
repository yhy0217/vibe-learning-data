package com.faire.catalogs.product_option_3d_models

import com.faire.catalogs.product_option_3d_models.endpoint.DeleteProductOption3dModelAction
import com.faire.catalogs.product_option_3d_models.endpoint.GenerateProductOption3dModelAction
import com.faire.catalogs.product_option_3d_models.endpoint.GetPublishedProductOption3dModelAction
import com.faire.catalogs.product_option_3d_models.endpoint.ListProductOption3dModelsAction
import com.faire.catalogs.product_option_3d_models.endpoint.UploadProductOption3dModelAction
import com.faire.catalogs.product_option_3d_models.jobs.GenerateProductOption3dModelJob
import com.faire.catalogs.product_option_3d_models.jobs.handlers.GenerateProductOption3dModelJobHandler
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

object ProductOption3dModelsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<ListProductOption3dModelsAction>())
        install(WebActionModule.create<GetPublishedProductOption3dModelAction>())
        install(WebActionModule.create<UploadProductOption3dModelAction>())
        install(WebActionModule.create<GenerateProductOption3dModelAction>())
        install(WebActionModule.create<DeleteProductOption3dModelAction>())
        install(
            AmazonSqsQueueConfig
                .builder<GenerateProductOption3dModelJob>()
                .queueName("generate-product-option-3d-model")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<GenerateProductOption3dModelJobHandler>()
                .maxAttempts(100)
                .consumersPerWorker(1)
                .buildModule(),
        )
    }
}
