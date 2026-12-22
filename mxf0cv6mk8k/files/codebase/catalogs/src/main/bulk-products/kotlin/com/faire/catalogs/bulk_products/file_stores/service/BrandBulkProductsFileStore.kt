package com.faire.catalogs.bulk_products.file_stores.service

import com.faire.common.Token
import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.format.DateTimeFormat
import org.joda.time.format.DateTimeFormatter

private val DATE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormat.forPattern("YYYY/MM/dd")
private const val S3_BUCKET_NAME = "catalogs-bulkimportruns"
private const val LEGACY_S3_BUCKET_NAME = "bulkimportruns"
private const val SIGNED_URL_EXPIRATION_MINUTES = 10

@Singleton
internal class BrandBulkProductsFileStore @Inject constructor(
    private val clock: Clock,
) : LegacyBucketFallbackFileStore(S3_BUCKET_NAME, LEGACY_S3_BUCKET_NAME, SIGNED_URL_EXPIRATION_MINUTES) {
    fun getDocumentId(bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>): String {
        val dateString = clock.currentDateTime().toString(DATE_TIME_FORMATTER)
        val randomToken = TokenCharGenerators.SECURE.generate(length = 5)
        return "$dateString/$bulkProductImportRunToken/$randomToken"
    }
}
