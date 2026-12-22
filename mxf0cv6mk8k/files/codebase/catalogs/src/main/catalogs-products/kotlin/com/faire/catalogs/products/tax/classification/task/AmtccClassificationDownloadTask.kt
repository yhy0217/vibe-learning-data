package com.faire.catalogs.products.tax.classification.task

import com.faire.catalogs.products.tax.classification.jobs.AmtccClassificationDownloadJob
import com.faire.catalogs.products.tax.classification.metrics.AmtccClassificationMetric
import com.faire.catalogs.products.tax.classification.metrics.AmtccClassificationMetric.Operation
import com.faire.catalogs.products.tax.classification.metrics.AmtccClassificationMetric.Result
import com.faire.catalogs.products.tax.classification.service.AmtccProcessedFileTracker
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import com.faire.vendor.amtcc.AmtccSftpService
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXES)

@Singleton
@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationDownloadTask @Inject constructor(
    private val sftpService: AmtccSftpService,
    private val processedFileTracker: AmtccProcessedFileTracker,
    private val jobPublisher: JobPublisher,
) : Task {

    override fun doWork() {
        val available = sftpService.listCompletedClassificationFiles()
        val newFiles = available.filterNot { processedFileTracker.isProcessed(it) }

        if (newFiles.isEmpty()) {
            logger.info(
                "AMTCC download: no new classification files",
                mapOf("availableCount" to available.size),
            )
            AmtccClassificationMetric.record(
                1L,
                AmtccClassificationMetric.Labels.OPERATION withValue Operation.SFTP_LIST,
                AmtccClassificationMetric.Labels.RESULT withValue Result.SKIP,
            )
            return
        }

        val jobs = newFiles.map { AmtccClassificationDownloadJob(filename = it) }
        logger.info(
            "Publishing AMTCC classification download jobs",
            mapOf(
                "availableCount" to available.size,
                "newFileCount" to newFiles.size,
            ),
        )
        jobPublisher.publishInBatch(jobs)
    }
}
