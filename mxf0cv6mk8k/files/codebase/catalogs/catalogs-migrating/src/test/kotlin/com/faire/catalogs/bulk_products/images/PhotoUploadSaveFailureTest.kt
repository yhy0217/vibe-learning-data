package com.faire.catalogs.bulk_products.images

import com.amazonaws.AmazonClientException
import com.amazonaws.AmazonServiceException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoUploadSaveFailureTest {

    @Test
    fun `logs only the cause for a rejected name or a full folder`() {
        assertThat(PhotoUploadSaveFailure(PhotoUploadSaveFailure.Cause.NAME_CHECK).logMetadata())
            .containsExactlyEntriesOf(mapOf("save-failure-cause" to "NAME_CHECK"))
        assertThat(PhotoUploadSaveFailure(PhotoUploadSaveFailure.Cause.FOLDER_CAP).logMetadata())
            .containsExactlyEntriesOf(mapOf("save-failure-cause" to "FOLDER_CAP"))
    }

    @Test
    fun `an S3 error on the put logs its status, error code and class`() {
        val failure = PhotoUploadSaveFailure.fromStorageError(s3Error(503, "SlowDown"))

        assertThat(failure.logMetadata()).containsExactlyEntriesOf(
            mapOf(
                "save-failure-cause" to "PUT",
                "s3-status-code" to 503,
                "s3-error-code" to "SlowDown",
                "exception-class" to "AmazonServiceException",
            ),
        )
    }

    @Test
    fun `a failed hash read logs the read's own error under its own cause`() {
        val failure = PhotoUploadSaveFailure.fromStorageError(PhotoUploadHashReadException(s3Error(403, "AccessDenied")))

        assertThat(failure.logMetadata()).containsExactlyEntriesOf(
            mapOf(
                "save-failure-cause" to "HASH_READ",
                "s3-status-code" to 403,
                "s3-error-code" to "AccessDenied",
                "exception-class" to "AmazonServiceException",
            ),
        )
    }

    @Test
    fun `a client-side error with no S3 response logs its class only`() {
        val failure = PhotoUploadSaveFailure.fromStorageError(AmazonClientException("Unable to execute HTTP request"))

        assertThat(failure.logMetadata()).containsExactlyEntriesOf(
            mapOf("save-failure-cause" to "PUT", "exception-class" to "AmazonClientException"),
        )
    }

    private fun s3Error(statusCode: Int, errorCode: String): AmazonServiceException {
        return AmazonServiceException("S3 error").apply {
            this.statusCode = statusCode
            this.errorCode = errorCode
        }
    }
}
