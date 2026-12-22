package com.faire.catalogs.bulk_products.images

import com.amazonaws.AmazonClientException
import com.amazonaws.AmazonServiceException

private const val CAUSE_KEY = "save-failure-cause"
private const val S3_STATUS_CODE_KEY = "s3-status-code"
private const val S3_ERROR_CODE_KEY = "s3-error-code"
private const val EXCEPTION_CLASS_KEY = "exception-class"

/**
 * Why a photo upload ended as a failed save. The brand gets the same message for every cause, so these log fields are
 * what tells a rejected name, a full folder, an S3 error on the put and a failed read of the stored photo's hash apart.
 * Both image stores' savers log them under the same keys. They never hold the file name or the S3 key, since both
 * carry brand-chosen text.
 */
data class PhotoUploadSaveFailure(
    val cause: Cause,
    val s3StatusCode: Int? = null,
    val s3ErrorCode: String? = null,
    val exceptionClass: String? = null,
) {
    enum class Cause {
        NAME_CHECK,
        FOLDER_CAP,
        PUT,
        HASH_READ,
    }

    fun logMetadata(): Map<String, Any> {
        return buildMap {
            put(CAUSE_KEY, cause.name)
            s3StatusCode?.let { put(S3_STATUS_CODE_KEY, it) }
            s3ErrorCode?.let { put(S3_ERROR_CODE_KEY, it) }
            exceptionClass?.let { put(EXCEPTION_CLASS_KEY, it) }
        }
    }

    companion object {
        /** The exception's message is left out on purpose: S3 SDK messages can quote the request, key included. */
        fun fromStorageError(error: AmazonClientException): PhotoUploadSaveFailure {
            val (cause, s3Error) = when (error) {
                is PhotoUploadHashReadException -> Cause.HASH_READ to error.readError
                else -> Cause.PUT to error
            }
            val serviceError = s3Error as? AmazonServiceException
            return PhotoUploadSaveFailure(
                cause = cause,
                s3StatusCode = serviceError?.statusCode,
                s3ErrorCode = serviceError?.errorCode,
                exceptionClass = s3Error.javaClass.simpleName,
            )
        }
    }
}

/**
 * Thrown by an image store when the put found the name taken and reading the stored photo's hash then failed, so the
 * caller can log that apart from a failed put. It stays an [AmazonClientException] so callers that treat any S3 error
 * as a failed save keep doing so.
 */
class PhotoUploadHashReadException(
    val readError: AmazonClientException,
) : AmazonClientException("Could not read the hash of a stored photo upload", readError)
