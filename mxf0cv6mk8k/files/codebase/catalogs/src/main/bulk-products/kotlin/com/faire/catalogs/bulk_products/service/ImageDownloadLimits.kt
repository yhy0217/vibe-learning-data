package com.faire.catalogs.bulk_products.service

private const val DEFAULT_MAX_IMAGE_SIZE_MB = 10

/**
 * Matches the size limit of the shared image validator in `backend-common`, which is internal to that module and can't
 * be referenced from here, so the bulk uploader keeps its own copy of the number.
 */
private const val LLM_BULK_UPLOAD_MAX_IMAGE_SIZE_MB = 50

private const val BYTES_PER_MB = 1024 * 1024

/**
 * The limits one bulk upload image download runs under, passed with each call because they can differ by brand while
 * [BulkImportImageDownloader] is a singleton. [maxSizeInBytes] bounds the downloaded body and the validated file, and
 * [retryTimeouts] retries a download that times out once, whether or not other transient failures are retried.
 */
internal data class ImageDownloadLimits(val maxSizeInBytes: Int, val retryTimeouts: Boolean) {
    val maxSizeInMegabytes: Int
        get() = maxSizeInBytes / BYTES_PER_MB

    companion object {
        val DEFAULT = ImageDownloadLimits(maxSizeInBytes = DEFAULT_MAX_IMAGE_SIZE_MB * BYTES_PER_MB, retryTimeouts = false)

        fun forExperiment(llmBulkUploadEnabled: Boolean): ImageDownloadLimits {
            return if (llmBulkUploadEnabled) {
                ImageDownloadLimits(maxSizeInBytes = LLM_BULK_UPLOAD_MAX_IMAGE_SIZE_MB * BYTES_PER_MB, retryTimeouts = true)
            } else {
                DEFAULT
            }
        }
    }
}
