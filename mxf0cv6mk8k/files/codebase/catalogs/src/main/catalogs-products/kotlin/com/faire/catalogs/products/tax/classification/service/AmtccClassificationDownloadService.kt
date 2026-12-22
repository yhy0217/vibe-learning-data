package com.faire.catalogs.products.tax.classification.service

import com.faire.catalogs.products.tax.classification.metrics.AmtccClassificationMetric
import com.faire.catalogs.products.tax.classification.metrics.AmtccClassificationMetric.Operation
import com.faire.catalogs.products.tax.classification.metrics.AmtccClassificationMetric.Result
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amtcc.AmtccDownloadResult
import com.faire.vendor.amtcc.AmtccSftpService
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXES)

@Singleton
@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationDownloadService @Inject constructor(
    private val sftpService: AmtccSftpService,
    private val parser: AmtccClassificationResultParser,
    private val validator: AmtccClassificationResultValidator,
    private val persister: AmtccClassificationResultPersister,
) {

    fun processFile(filename: String): AmtccDownloadResult {
        val downloadResult = sftpService.downloadClassificationFile(filename)
        recordSftpDownload(downloadResult)

        return when (downloadResult) {
            is AmtccDownloadResult.Failure -> downloadResult
            is AmtccDownloadResult.Skip -> downloadResult
            is AmtccDownloadResult.Success -> processContent(downloadResult)
        }
    }

    private fun processContent(download: AmtccDownloadResult.Success): AmtccDownloadResult {
        val parseResult = parser.parseProductOptions(download.content)
        if (parseResult.rows.isEmpty()) {
            logger.warn(
                "AMTCC download: file empty or no parseable rows",
                mapOf("filename" to download.filename, "malformedRowCount" to parseResult.malformedRowCount),
            )
            return AmtccDownloadResult.Skip("No parseable rows in ${download.filename}")
        }

        val validationResult = validator.validateProductOptionBatch(parseResult.rows)
        if (validationResult.valid.isEmpty()) {
            logger.warn(
                "AMTCC download: no valid rows after validation",
                mapOf(
                    "filename" to download.filename,
                    "invalidRowCount" to validationResult.invalid.size,
                ),
            )
            return AmtccDownloadResult.Skip("No valid rows in ${download.filename}")
        }

        val persistResult = persister.persistProductOptionResults(
            validResults = validationResult.valid,
            batchId = download.filename,
        )
        AmtccClassificationMetric.record(
            persistResult.totalProcessed.toLong(),
            AmtccClassificationMetric.Labels.OPERATION withValue Operation.PERSIST_PRODUCT_OPTION,
            AmtccClassificationMetric.Labels.RESULT withValue Result.SUCCESS,
        )
        logger.info(
            "AMTCC download completed",
            mapOf(
                "filename" to download.filename,
                "parsedRowCount" to parseResult.rows.size,
                "malformedRowCount" to parseResult.malformedRowCount,
                "validRowCount" to validationResult.valid.size,
                "invalidRowCount" to validationResult.invalid.size,
                "created" to persistResult.created,
                "updated" to persistResult.updated,
                "skipped" to persistResult.skipped,
            ),
        )
        return download
    }

    private fun recordSftpDownload(result: AmtccDownloadResult) {
        val outcome = when (result) {
            is AmtccDownloadResult.Success -> Result.SUCCESS
            is AmtccDownloadResult.Failure -> Result.FAILURE
            is AmtccDownloadResult.Skip -> Result.SKIP
        }
        AmtccClassificationMetric.record(
            1L,
            AmtccClassificationMetric.Labels.OPERATION withValue Operation.SFTP_DOWNLOAD,
            AmtccClassificationMetric.Labels.RESULT withValue outcome,
        )
    }
}
