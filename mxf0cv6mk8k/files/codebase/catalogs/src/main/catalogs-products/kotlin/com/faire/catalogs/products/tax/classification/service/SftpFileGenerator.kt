package com.faire.catalogs.products.tax.classification.service

import com.faire.common.SecureCsvWriter
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.opencsv.CSVWriter
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.io.StringWriter
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.TAXES)

/** Maximum allowed CSV file size in bytes (100 MB). */
private const val MAX_AMTCC_FILE_SIZE_BYTES = 100 * 1024 * 1024

/**
 * Generates CSV files per AMTCC schema for product classification submission.
 * Produces content and filename for product-options batches.
 */
@TagProductArea(ProductArea.TAXES)
@Singleton
internal class SftpFileGenerator(
    private val maxFileSizeBytes: Int,
) {
    @Inject
    constructor() : this(MAX_AMTCC_FILE_SIZE_BYTES)

    /**
     * Generates a product-options CSV per AMTCC schema.
     * @param rows product-option classification rows
     * @param batchId batch identifier
     * @param timestamp batch timestamp
     * @return pair of (filename, CSV content)
     */
    fun generateProductOptionsCsv(
        rows: List<AmtccProductOptionRow>,
        batchId: String,
        timestamp: Instant,
    ): GeneratedCsvFile {
        validateRequiredFields(rows)
        val filename = AmtccFileNaming.productOptionsFileName(batchId, timestamp)
        val content = buildProductOptionsCsvContent(rows)
        validateFileSize(content, filename)
        logger.info(
            "Generated AMTCC product options CSV",
            mapOf(
                "filename" to filename,
                "batchId" to batchId,
                "productCount" to rows.size,
            ),
        )
        return GeneratedCsvFile(filename = filename, content = content)
    }

    /**
     * Writes CSV content to a temporary file for upload staging.
     * Caller must call [cleanupTempFile] after upload.
     */
    fun writeToTempFile(filename: String, content: String): Path {
        val path = Files.createTempFile("amtcc_", "_$filename")
        Files.writeString(path, content)
        return path
    }

    /** Deletes the temporary file. Safe to call if file was already deleted. */
    fun cleanupTempFile(path: Path) {
        Files.deleteIfExists(path)
    }

    private fun validateFileSize(content: String, filename: String) {
        val sizeBytes = content.toByteArray(Charsets.UTF_8).size
        require(sizeBytes <= maxFileSizeBytes) {
            "AMTCC file $filename exceeds size limit: $sizeBytes bytes > $maxFileSizeBytes"
        }
    }

    private fun validateRequiredFields(rows: List<AmtccProductOptionRow>) {
        for ((index, row) in rows.withIndex()) {
            val missing = AmtccFileSchema.ProductOptions.REQUIRED_FIELDS.filter { field ->
                getRequiredFieldValue(row, field).isBlank()
            }
            require(missing.isEmpty()) {
                "Row $index missing required AMTCC fields: $missing. " +
                    "product_option_token=${row.productOptionToken}"
            }
        }
    }

    private fun getRequiredFieldValue(row: AmtccProductOptionRow, field: String): String =
        when (field) {
            AmtccFileSchema.ProductOptions.TAXONOMY_TYPE_NAME -> row.taxonomyTypeName
            AmtccFileSchema.ProductOptions.PRODUCT_TOKEN -> row.productToken
            AmtccFileSchema.ProductOptions.PRODUCT_OPTION_TOKEN -> row.productOptionToken
            AmtccFileSchema.ProductOptions.PRODUCT_NAME -> row.productName
            else -> ""
        }

    private fun buildProductOptionsCsvContent(rows: List<AmtccProductOptionRow>): String {
        StringWriter().use { writer ->
            SecureCsvWriter(CSVWriter(writer)).use { csvWriter ->
                csvWriter.writeNext(AmtccFileSchema.ProductOptions.HEADER_ORDER.toTypedArray())
                for (row in rows) {
                    csvWriter.writeNext(row.toCsvValues().toTypedArray())
                }
            }
            return writer.toString()
        }
    }
}

/**
 * Result of CSV generation: filename and content for upload.
 */
data class GeneratedCsvFile(
    val filename: String,
    val content: String,
)
