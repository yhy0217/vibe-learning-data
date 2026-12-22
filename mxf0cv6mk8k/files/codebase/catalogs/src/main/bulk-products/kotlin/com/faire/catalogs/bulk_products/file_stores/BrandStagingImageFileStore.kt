package com.faire.catalogs.bulk_products.file_stores

import com.amazonaws.AmazonServiceException
import com.amazonaws.services.s3.AmazonS3
import com.amazonaws.services.s3.model.CopyObjectRequest
import com.amazonaws.services.s3.model.ListObjectsRequest
import com.faire.catalogs.bulk_products.file_stores.service.LegacyBucketFallbackFileStore
import com.faire.catalogs.images.events.ImageEventConsumer
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.env.Env
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.images.InternalImageClient
import com.faire.images.toImage
import com.faire.images.toImageEvent
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.retailers.internal_service.UpdateImagesRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.ByteString.Companion.toByteString
import org.apache.commons.io.input.CountingInputStream
import java.io.InputStream
import java.net.HttpURLConnection

private const val S3_BUCKET_SUFFIX = "catalogs-brandimagestore"
private const val LEGACY_S3_BUCKET_SUFFIX = "brandimagestore"
private const val S3_BUCKET_REGION = "us-east-1"

/** S3 returns user metadata keys in lower case, so the key is stored that way to read back unchanged. */
private const val CONTENT_SHA256_METADATA_KEY = "content-sha256"

@Singleton
internal class BrandStagingImageFileStore @Inject constructor(
    env: Env,
    private val amazonS3: AmazonS3,
    private val transactor: Transactor,
    private val internalImageClient: InternalImageClient,
    private val imageEventConsumer: ImageEventConsumer,
) : LegacyBucketFallbackFileStore(
    bucketName = S3Buckets.getBucket(env, S3_BUCKET_SUFFIX, S3_BUCKET_REGION),
    legacyBucketName = S3Buckets.getBucket(env, LEGACY_S3_BUCKET_SUFFIX, S3_BUCKET_REGION),
) {
    fun save(
        brandToken: Token<BRAND>,
        key: String,
        inputStream: InputStream,
    ): Int {
        val countingStream = CountingInputStream(inputStream)
        saveToS3(getFullKey(brandToken, key), countingStream)
        return countingStream.count
    }

    fun delete(
        brandToken: Token<BRAND>,
        key: String,
    ) {
        deleteFromS3(getFullKey(brandToken, key))
    }

    /**
     * [subKey] names a folder, such as an import run, and is listed as `<subKey>/`. S3 prefixes match raw
     * characters, so without the slash listing run `abc` would also return the images of run `abcd`.
     */
    fun getImageKeys(
        brandToken: Token<BRAND>,
        subKey: String?,
    ): Set<String> {
        val folder = subKey?.takeIf { it.isNotEmpty() }?.let { "${it.removeSuffix("/")}/" }
        return listKeys(getFullKey(brandToken, folder.orEmpty()))
            .mapToSet { it.removePrefix(getFullKey(brandToken, "")) }
    }

    fun moveToImageBucket(brandToken: Token<BRAND>, s3Key: String, sequence: Long): Image? {
        val imageBytes = readFile(getFullKey(brandToken, s3Key)) { inputStream ->
            inputStream.readAllBytes()
        } ?: return null

        val ownerUserToken = transactor.callPrimaryReadOnly { session ->
            BrandQueries.findByToken(session, brandToken).ownerUserToken
        }
        checkNotNull(ownerUserToken) { "Brand $brandToken has no owner user to own image $s3Key" }

        val uploadedImage = internalImageClient.upload(
            imageData = imageBytes.toByteString(),
            ownerUserToken = ownerUserToken,
            filename = s3Key,
        )
        val sequencedImage = internalImageClient.updateImages(
            listOf(
                UpdateImagesRequest.ImageUpdate(
                    token = uploadedImage.token,
                    sequence = sequence,
                ),
            ),
        ).single()
        imageEventConsumer.consumeBatch(listOf(sequencedImage.toImageEvent()))
        return sequencedImage.toImage()
    }

    /**
     * Stores [bytes] only if nothing is stored at [subKey] yet, so a retried or concurrent upload never replaces a
     * photo another request already stored. [contentSha256] is kept with the object so a later caller can tell whether
     * the stored photo is the one it is trying to store.
     *
     * This and the other photo-upload methods below use only the catalogs bucket: their keys are newer than the
     * legacy bucket, so it has nothing to fall back to, and catalogs cannot write there.
     *
     * @return true when the bytes were stored, false when an object already existed at [subKey].
     */
    fun saveIfAbsent(
        brandToken: Token<BRAND>,
        subKey: String,
        bytes: ByteArray,
        contentSha256: String,
    ): Boolean {
        return s3Client.putConditional(
            bucketName = getBucketName(),
            fileName = getFullKey(brandToken, subKey),
            inputStream = bytes.inputStream(),
            contentLength = bytes.size.toLong(),
            customMetadata = mapOf(CONTENT_SHA256_METADATA_KEY to contentSha256),
        )
    }

    /**
     * The hash [saveIfAbsent] stored with the object at [subKey], or null when there is no object or it has no hash.
     * A failed read throws instead of returning null, so a caller never mistakes an S3 error for a different photo.
     * It reads from [AmazonS3] directly because [S3Client.getCustomMetadata] returns an empty map on any error.
     */
    fun getContentSha256(brandToken: Token<BRAND>, subKey: String): String? {
        val metadata = try {
            amazonS3.getObjectMetadata(getBucketName(), getFullKey(brandToken, subKey))
        } catch (e: AmazonServiceException) {
            if (e.statusCode == HttpURLConnection.HTTP_NOT_FOUND) return null
            throw e
        }
        return metadata.userMetadata[CONTENT_SHA256_METADATA_KEY]
    }

    /**
     * Every key under [subKeyPrefix], relative to the brand's prefix, with its size in bytes, in key order. The prefix
     * must end with `/` so that one folder's listing never includes a sibling folder whose name starts the same way.
     */
    fun listWithSizes(brandToken: Token<BRAND>, subKeyPrefix: String): Map<String, Long> {
        require(subKeyPrefix.endsWith("/")) { "Prefix $subKeyPrefix must end with /" }
        val brandPrefix = getFullKey(brandToken, "")
        val request = ListObjectsRequest()
            .withBucketName(getBucketName())
            .withPrefix(brandPrefix + subKeyPrefix)
        return s3Client.listObjectsPaginated(request).asSequence()
            .flatMap { it.objectSummaries }
            .associate { it.key.removePrefix(brandPrefix) to it.size }
    }

    /**
     * Copies an object within the brand's prefix without downloading it, replacing whatever is stored at
     * [destinationSubKey] so a retried copy succeeds. It copies through [AmazonS3] directly because [S3Client.copy]
     * logs every object with its brand-supplied key, and a mapped run copies every photo of its upload, so callers log
     * one summary per run instead.
     */
    fun copy(
        brandToken: Token<BRAND>,
        sourceSubKey: String,
        destinationSubKey: String,
    ) {
        val bucketName = s3Client.bucketName(getBucketName())
        amazonS3.copyObject(
            CopyObjectRequest(
                bucketName,
                getFullKey(brandToken, sourceSubKey),
                bucketName,
                getFullKey(brandToken, destinationSubKey),
            ),
        )
    }

    private fun getFullKey(
        brandToken: Token<BRAND>,
        key: String,
    ): String {
        return "${brandToken.id}/$key"
    }
}
