package com.faire.catalogs.products.tax.classification.service

import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.vendor.amtcc.AmtccSftpService
import com.faire.vendor.amtcc.AmtccUploadResult
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.nio.file.Path
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.TAXES)

/**
 * Orchestrates AMTCC product classification CSV generation, temporary storage, upload, and cleanup.
 */
@TagProductArea(ProductArea.TAXES)
@Singleton
class AmtccClassificationUploadService @Inject internal constructor(
    private val sftpFileGenerator: SftpFileGenerator,
    private val amtccSftpService: AmtccSftpService,
    private val clock: Clock,
) {

    /**
     * Generates CSV, writes to temp file, uploads to AMTCC SFTP, and cleans up.
     * @param rows product-option classification rows
     * @param batchId batch identifier
     * @return upload result (Success, Failure, or Skip)
     */
    fun uploadProductOptionsClassification(
        rows: List<AmtccProductOptionRow>,
        batchId: String,
    ): AmtccUploadResult {
        if (rows.isEmpty()) {
            logger.info("Skipping AMTCC upload: no rows to process", mapOf("batchId" to batchId))
            return AmtccUploadResult.Skip("No rows to upload")
        }
        val timestamp: Instant = clock.currentInstant()
        val generated = sftpFileGenerator.generateProductOptionsCsv(rows, batchId, timestamp)
        var tempPath: Path? = null
        try {
            tempPath = sftpFileGenerator.writeToTempFile(generated.filename, generated.content)
            val result = amtccSftpService.uploadClassificationFile(generated.filename, generated.content)
            logger.info(
                "AMTCC classification upload completed",
                mapOf(
                    "batchId" to batchId,
                    "timestamp" to timestamp.epochSecond,
                    "productCount" to rows.size,
                    "filename" to generated.filename,
                ),
            )
            return result
        } finally {
            val path = tempPath
            if (path != null) {
                try {
                    sftpFileGenerator.cleanupTempFile(path)
                } catch (e: Exception) {
                    logger.warn(
                        e,
                        "Failed to delete AMTCC temp file after upload",
                        mapOf(
                            "batchId" to batchId,
                            "path" to path.toString(),
                        ),
                    )
                }
            }
        }
    }
}
