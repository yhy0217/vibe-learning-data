package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.proto.data.ImageBatchUploadFailureCode

/**
 * Gives clients a stable, machine-readable reason for each photo rejected by an image batch upload, so they can
 * group failures without parsing the localized message.
 *
 * The `when` has no `else` branch on purpose: adding a [BulkImageFailureReason] fails the build until someone
 * decides which code clients should see for it.
 */
internal object ImageBatchFailureCodeResolver {
    fun resolve(reason: BulkImageFailureReason): ImageBatchUploadFailureCode {
        return when (reason) {
            BulkImageFailureReason.UNSUPPORTED_FORMAT -> ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNSUPPORTED_FORMAT
            BulkImageFailureReason.TOO_LARGE_BYTES -> ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_TOO_MANY_BYTES
            BulkImageFailureReason.TOO_LARGE_PIXELS -> ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_TOO_MANY_PIXELS
            BulkImageFailureReason.SAVE_FAILED -> ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED
            BulkImageFailureReason.DUPLICATE_FILE_NAME -> ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_DUPLICATE_FILE_NAME
            // Download reasons only come from fetching image URLs; saving an uploaded photo never produces them.
            BulkImageFailureReason.HTTP_2XX,
            BulkImageFailureReason.HTTP_3XX,
            BulkImageFailureReason.HTTP_4XX,
            BulkImageFailureReason.HTTP_5XX,
            BulkImageFailureReason.HTTP_OTHER,
            BulkImageFailureReason.TOO_MANY_REDIRECTS,
            BulkImageFailureReason.INVALID_URL,
            BulkImageFailureReason.EMPTY_BODY,
            BulkImageFailureReason.TIMEOUT,
            BulkImageFailureReason.SSL_ERROR,
            BulkImageFailureReason.OTHER_EXCEPTION,
            -> ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNKNOWN
        }
    }
}
