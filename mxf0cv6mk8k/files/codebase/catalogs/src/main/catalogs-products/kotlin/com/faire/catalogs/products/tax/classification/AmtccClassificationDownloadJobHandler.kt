package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.products.tax.classification.jobs.AmtccClassificationDownloadJob
import com.faire.catalogs.products.tax.classification.service.AmtccClassificationDownloadService
import com.faire.catalogs.products.tax.classification.service.AmtccProcessedFileTracker
import com.faire.catalogs.products.tax.classification.task.AmtccClassificationDownloadTask
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amtcc.AmtccDownloadResult
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXES)

/**
 * Processes one Avalara result file from the AMTCC outbound SFTP folder.
 *
 * For the filename in [AmtccClassificationDownloadJob], delegates to
 * [AmtccClassificationDownloadService] to download → parse → validate → persist the
 * product-option tax codes. On success, records the filename via
 * [AmtccProcessedFileTracker] so the cron task never re-enqueues it.
 *
 * Failures retry (transient SFTP/network), skips are final but harmless (e.g. empty
 * file). The cron task ([AmtccClassificationDownloadTask]) is what discovers new
 * files and publishes jobs to this handler.
 */
@Singleton
@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationDownloadJobHandler @Inject constructor(
    private val downloadService: AmtccClassificationDownloadService,
    private val processedFileTracker: AmtccProcessedFileTracker,
) : JobHandler<AmtccClassificationDownloadJob> {

    override fun handle(job: AmtccClassificationDownloadJob): JobRun {
        return when (val result = downloadService.processFile(job.filename)) {
            is AmtccDownloadResult.Success -> {
                processedFileTracker.markProcessed(job.filename)
                logger.info("AMTCC download succeeded", mapOf("filename" to job.filename))
                JobRun.done()
            }
            is AmtccDownloadResult.Failure -> {
                val metadata = mapOf("filename" to job.filename, "errorMessage" to result.errorMessage)
                val cause = result.cause
                if (cause != null) {
                    logger.warn(cause, "AMTCC download failed, will retry", metadata)
                } else {
                    logger.warn("AMTCC download failed, will retry", metadata)
                }
                JobRun.retry(message = result.errorMessage, cause = result.cause)
            }
            is AmtccDownloadResult.Skip -> {
                logger.info(
                    "AMTCC download skipped",
                    mapOf("filename" to job.filename, "reason" to result.skipMessage),
                )
                JobRun.skip(message = result.skipMessage)
            }
        }
    }
}
