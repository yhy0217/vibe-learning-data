package com.faire.catalogs.bulk_products.file_stores.service

import com.amazonaws.services.s3.model.ListObjectsRequest
import com.faire.core.vendor.amazon.s3.S3Client
import jakarta.inject.Inject
import jakarta.inject.Named
import okhttp3.HttpUrl
import java.io.InputStream

private const val DEFAULT_SIGNED_URL_EXPIRATION_MINUTES = 5
private const val LEGACY_DELETION_PREFIX = "legacy-deletions/"

/**
 * Writes go only to [bucketName]. Reads fall back to [legacyBucketName], the monolith bucket that held files
 * written before catalogs owned its own bucket, when the key is missing from [bucketName]. Catalogs can only read
 * the legacy bucket, so deleting a legacy-only key records a marker under [LEGACY_DELETION_PREFIX] in [bucketName]
 * that hides the legacy copy from reads.
 */
internal abstract class LegacyBucketFallbackFileStore(
    private val bucketName: String,
    private val legacyBucketName: String,
    private val signedUrlExpirationMinutes: Int = DEFAULT_SIGNED_URL_EXPIRATION_MINUTES,
) {
    @Inject
    protected lateinit var s3Client: S3Client

    @Inject
    @field:Named("documents-bucket-name")
    private lateinit var documentsBucketName: String

    fun getBucketName(): String = s3Client.bucketName(bucketName)

    fun getLegacyBucketName(): String = s3Client.bucketName(legacyBucketName)

    open fun saveToS3(documentId: String, inputStream: InputStream) {
        s3Client.put(bucketName = getBucketName(), fileName = documentId, inputStream = inputStream)
        clearLegacyDeletion(documentId)
    }

    fun saveToS3(documentId: String, fileContents: String) {
        s3Client.put(bucketName = getBucketName(), fileName = documentId, content = fileContents)
        clearLegacyDeletion(documentId)
    }

    fun deleteFromS3(documentId: String) {
        s3Client.deleteFile(getBucketName(), documentId)
        if (s3Client.exists(getLegacyBucketName(), documentId)) {
            s3Client.put(bucketName = getBucketName(), fileName = legacyDeletionKey(documentId), content = "")
        }
    }

    fun getFromS3(documentId: String, byteRange: LongRange? = null): InputStream? {
        return s3Client.getInputStream(getBucketName(), documentId, byteRange)
            ?: legacyRead(documentId) { s3Client.getInputStream(getLegacyBucketName(), documentId, byteRange) }
    }

    fun checkExistsInS3(documentId: String): Boolean {
        return s3Client.exists(getBucketName(), documentId) ||
            legacyRead(documentId) { s3Client.exists(getLegacyBucketName(), documentId) } == true
    }

    fun getObjectSizeInS3(documentId: String): Long? {
        return s3Client.getObjectSize(getBucketName(), documentId)
            ?: legacyRead(documentId) { s3Client.getObjectSize(getLegacyBucketName(), documentId) }
    }

    fun getSignedDocumentUrl(documentId: String, downloadedFileName: String): HttpUrl? {
        return s3Client.getSignedUrl(
            bucketName = getReadBucketName(documentId),
            fileName = documentId,
            expirationMinutes = signedUrlExpirationMinutes,
            originalFileName = downloadedFileName,
        )
    }

    fun moveFileToBucket(sourceFileName: String, destinationFileName: String) {
        s3Client.copy(
            sourceFileName = sourceFileName,
            sourceBucketName = documentsBucketName,
            destinationFileName = destinationFileName,
            destinationBucketName = getBucketName(),
        )
        clearLegacyDeletion(destinationFileName)
    }

    protected fun <T> readFile(documentId: String, inputStreamProcessor: (InputStream) -> T?): T? {
        return s3Client.readFile(getBucketName(), documentId, inputStreamProcessor)
            ?: legacyRead(documentId) { s3Client.readFile(getLegacyBucketName(), documentId, inputStreamProcessor) }
    }

    protected fun listKeys(prefix: String): Set<String> {
        val deletedLegacyKeys = listBucketKeys(getBucketName(), legacyDeletionKey(prefix))
            .mapTo(mutableSetOf()) { it.removePrefix(LEGACY_DELETION_PREFIX) }
        val legacyKeys = listBucketKeys(getLegacyBucketName(), prefix) - deletedLegacyKeys
        return listBucketKeys(getBucketName(), prefix) + legacyKeys
    }

    private fun getReadBucketName(documentId: String): String {
        val isOnlyInLegacyBucket = !s3Client.exists(getBucketName(), documentId) &&
            legacyRead(documentId) { s3Client.exists(getLegacyBucketName(), documentId) } == true
        return if (isOnlyInLegacyBucket) getLegacyBucketName() else getBucketName()
    }

    private fun <T> legacyRead(documentId: String, read: () -> T?): T? {
        return if (s3Client.exists(getBucketName(), legacyDeletionKey(documentId))) null else read()
    }

    private fun clearLegacyDeletion(documentId: String) {
        val deletionKey = legacyDeletionKey(documentId)
        if (s3Client.exists(getBucketName(), deletionKey)) {
            s3Client.deleteFile(getBucketName(), deletionKey)
        }
    }

    private fun listBucketKeys(bucket: String, prefix: String): Set<String> {
        val request = ListObjectsRequest().withBucketName(bucket).withPrefix(prefix)
        return s3Client.listObjectsPaginated(request).flatMapTo(mutableSetOf()) { listing ->
            listing.objectSummaries.map { it.key }
        }
    }

    private fun legacyDeletionKey(documentId: String): String = "$LEGACY_DELETION_PREFIX$documentId"
}
