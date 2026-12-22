package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.products.tax.classification.service.AmtccClassificationUploadJob
import com.faire.catalogs.products.tax.classification.service.AmtccClassificationUploadService
import com.faire.catalogs.products.tax.classification.service.AmtccProductOptionRowBuilder
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amtcc.AmtccUploadResult
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXES)

@Singleton
@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationUploadJobHandler @Inject constructor(
    private val rowBuilder: AmtccProductOptionRowBuilder,
    private val uploadService: AmtccClassificationUploadService,
) : JobHandler<AmtccClassificationUploadJob> {

    override fun handle(job: AmtccClassificationUploadJob): JobRun {
        val rows = rowBuilder.buildProductOptionRows(job.productOptionTokens)
        return when (val result = uploadService.uploadProductOptionsClassification(rows, job.batchId)) {
            is AmtccUploadResult.Success -> {
                logger.info(
                    "AMTCC upload succeeded",
                    mapOf("batchId" to job.batchId, "remotePath" to result.remotePath, "rowCount" to rows.size),
                )
                JobRun.done()
            }
            is AmtccUploadResult.Failure -> {
                val metadata = mapOf(
                    "batchId" to job.batchId,
                    "errorMessage" to result.errorMessage,
                    "rowCount" to rows.size,
                )
                val cause = result.cause
                if (cause != null) {
                    logger.error(cause, "AMTCC upload failed, will retry", metadata)
                } else {
                    logger.error("AMTCC upload failed, will retry", metadata)
                }
                JobRun.retry(message = result.errorMessage, cause = result.cause)
            }
            is AmtccUploadResult.Skip -> {
                logger.info(
                    "AMTCC upload skipped",
                    mapOf("batchId" to job.batchId, "reason" to result.skipMessage, "rowCount" to rows.size),
                )
                JobRun.skip(message = result.skipMessage)
            }
        }
    }
}
