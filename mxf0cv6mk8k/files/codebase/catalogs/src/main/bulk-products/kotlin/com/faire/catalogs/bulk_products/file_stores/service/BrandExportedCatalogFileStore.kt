package com.faire.catalogs.bulk_products.file_stores.service

import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.format.DateTimeFormat
import org.joda.time.format.DateTimeFormatter

private val DATE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormat.forPattern("YYYY/MM/dd")
private const val S3_BUCKET_NAME = "catalogs-bulkproductexports"
private const val LEGACY_S3_BUCKET_NAME = "bulkproductexports"
private const val COLLECTION_BULK_ADD_ERROR_FILE_PREFIX = "collection-bulk-add-errors"

@Singleton
internal open class BrandExportedCatalogFileStore @Inject internal constructor(
    private val clock: Clock,
) : LegacyBucketFallbackFileStore(S3_BUCKET_NAME, LEGACY_S3_BUCKET_NAME) {
    fun getDocumentId(batch_operation_token: Token<BATCH_OPERATION>, chunkNumber: Int): String {
        val dateString = clock.currentDateTime().toString(DATE_TIME_FORMATTER)
        return "$dateString/$batch_operation_token/$chunkNumber"
    }

    fun getCollectionBulkAddErrorFileDocumentId(brandToken: Token<BRAND>, errorFileId: String): String {
        return "$COLLECTION_BULK_ADD_ERROR_FILE_PREFIX/${brandToken.id}/$errorFileId"
    }

    companion object {
        // Number of days from save after which the file expires on s3.
        // Keep this in sync with expiration set for bucket
        const val CATALOG_EXPIRATION_DAYS = 2
    }
}
