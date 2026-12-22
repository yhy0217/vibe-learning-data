package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.products.tax.classification.jobs.AmtccClassificationDownloadJob
import com.faire.catalogs.products.tax.classification.task.AmtccClassificationDownloadTask
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.tasks.TaskConfiguration
import com.faire.vendor.amtcc.modules.AmtccSftpModule

internal object AmtccClassificationDownloadModule : KAbstractModule() {
    override fun configure() {
        install(AmtccSftpModule)
        install(
            AmazonSqsQueueConfig
                .builder<AmtccClassificationDownloadJob>()
                .queueName("amtcc-classification-download")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<AmtccClassificationDownloadJobHandler>()
                .buildModule(),
        )
        install(
            TaskConfiguration.builder<AmtccClassificationDownloadTask>()
                .withCronSchedule("0 2 * * *")
                .buildModule(),
        )
    }
}
