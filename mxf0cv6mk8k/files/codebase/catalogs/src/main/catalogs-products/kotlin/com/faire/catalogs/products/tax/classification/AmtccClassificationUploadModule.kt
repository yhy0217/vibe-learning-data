package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.products.tax.classification.service.AmtccClassificationUploadJob
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.amtcc.modules.AmtccSftpModule

internal object AmtccClassificationUploadModule : KAbstractModule() {
    override fun configure() {
        install(AmtccSftpModule)
        install(
            AmazonSqsQueueConfig
                .builder<AmtccClassificationUploadJob>()
                .queueName("amtcc-classification-upload")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<AmtccClassificationUploadJobHandler>()
                .buildModule(),
        )
    }
}
