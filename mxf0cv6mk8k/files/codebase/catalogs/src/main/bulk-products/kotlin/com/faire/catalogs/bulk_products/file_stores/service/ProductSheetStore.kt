package com.faire.catalogs.bulk_products.file_stores.service

import com.faire.catalogs.bulk_products.images.PhotoAssignmentAudit
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.UnvalidatedRowChunk
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.SparseUnvalidatedSheetCsvAdapter
import com.faire.xlsx.sheets.UnvalidatedSheet
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.Buffer
import org.apache.commons.compress.utils.CountingOutputStream
import org.jetbrains.annotations.VisibleForTesting

private const val FILE_VALIDATED_CSV_SUFFIX = "file-validated-csv"
private const val ASSIGNMENT_AUDIT_PREFIX = "image-assignments-"

@Singleton
internal class ProductSheetStore @Inject constructor(
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    private val gson: Gson,
    bulkProductsFileStore: BrandBulkProductsFileStore,
) : LegacyBucketFallbackFileStore(
    bucketName = bulkProductsFileStore.getBucketName(),
    legacyBucketName = bulkProductsFileStore.getLegacyBucketName(),
) {

    fun saveChunksToS3(
        unvalidatedChunks: List<UnvalidatedRowChunk>,
        headers: List<UnvalidatedRow>,
        baseImportDocumentId: String,
    ): List<LongRange> {
        val byteRanges = mutableListOf<LongRange>()
        val documentId = getDocumentId(baseImportDocumentId)

        val buffer = Buffer()
        val countingOutputStream = CountingOutputStream(buffer.outputStream())
        var currentStartingByte = 0L

        // write all the chunks to one sheet
        for (unvalidatedChunk in unvalidatedChunks) {
            val productRows = unvalidatedChunk.rows
            // prepend header rows before each chunk
            val tempSheet = UnvalidatedSheet(name = "", rows = headers + productRows)
            SparseUnvalidatedSheetCsvAdapter.toCsv(tempSheet, countingOutputStream.bufferedWriter())

            val totalBytesWritten = countingOutputStream.bytesWritten
            // Byte range is 0 indexed
            val byteRangeForChunk = LongRange(start = currentStartingByte, endInclusive = totalBytesWritten - 1)
            byteRanges.add(byteRangeForChunk)
            currentStartingByte = totalBytesWritten
        }

        saveToS3(documentId, buffer.inputStream())
        return byteRanges
    }

    fun getProductSheet(baseImportDocumentId: String, byteRange: LongRange): UnvalidatedSheet? {
        return getFromS3(getDocumentId(baseImportDocumentId), byteRange)?.let { inputStream ->
            SparseUnvalidatedSheetCsvAdapter.fromCsv(
                bufferedReader = inputStream.bufferedReader(),
                sheetName = bulkUploaderLocalizedStrings.getProducts(),
            )
        }
    }

    fun saveFileValidatedSheet(sheet: UnvalidatedSheet, baseImportDocumentId: String) {
        val buffer = Buffer()
        SparseUnvalidatedSheetCsvAdapter.toCsv(sheet, buffer.outputStream().bufferedWriter())
        saveToS3(getFileValidatedDocumentId(baseImportDocumentId), buffer.inputStream())
    }

    fun getFileValidatedSheet(baseImportDocumentId: String, sheetName: String): UnvalidatedSheet? {
        return getFromS3(getFileValidatedDocumentId(baseImportDocumentId))?.let { inputStream ->
            SparseUnvalidatedSheetCsvAdapter.fromCsv(
                bufferedReader = inputStream.bufferedReader(),
                sheetName = sheetName,
            )
        }
    }

    /**
     * One object per pass, kept apart from the chunk document so that document and the byte ranges in jobs already
     * published stay as they are.
     */
    fun saveAssignmentAudit(
        audit: PhotoAssignmentAudit,
        baseImportDocumentId: String,
        batchOperationToken: Token<BATCH_OPERATION>,
    ) {
        saveToS3(getAssignmentAuditDocumentId(baseImportDocumentId, batchOperationToken), gson.toJson(audit))
    }

    fun getAssignmentAudit(
        baseImportDocumentId: String,
        batchOperationToken: Token<BATCH_OPERATION>,
    ): PhotoAssignmentAudit? {
        return getFromS3(getAssignmentAuditDocumentId(baseImportDocumentId, batchOperationToken))?.use { inputStream ->
            gson.fromJson(inputStream.bufferedReader(), PhotoAssignmentAudit::class.java)
        }
    }

    @VisibleForTesting
    fun getDocumentId(baseImportDocumentId: String): String {
        return siblingDocumentId(baseImportDocumentId, "csv")
    }

    @VisibleForTesting
    fun getFileValidatedDocumentId(baseImportDocumentId: String): String {
        return siblingDocumentId(baseImportDocumentId, FILE_VALIDATED_CSV_SUFFIX)
    }

    @VisibleForTesting
    fun getAssignmentAuditDocumentId(
        baseImportDocumentId: String,
        batchOperationToken: Token<BATCH_OPERATION>,
    ): String {
        return siblingDocumentId(baseImportDocumentId, "$ASSIGNMENT_AUDIT_PREFIX${batchOperationToken.id}")
    }

    private fun siblingDocumentId(baseImportDocumentId: String, suffix: String): String {
        return "${baseImportDocumentId.substringBeforeLast(delimiter = '/')}/$suffix"
    }
}
