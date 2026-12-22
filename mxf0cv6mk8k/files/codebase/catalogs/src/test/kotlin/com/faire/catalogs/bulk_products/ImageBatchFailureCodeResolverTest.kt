package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.ImageBatchFailureCodeResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ImageBatchUploadFailureCode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImageBatchFailureCodeResolverTest {
    @ParameterizedTest
    @CsvSource(
        "UNSUPPORTED_FORMAT, IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNSUPPORTED_FORMAT",
        "TOO_LARGE_BYTES, IMAGE_BATCH_UPLOAD_FAILURE_CODE_TOO_MANY_BYTES",
        "TOO_LARGE_PIXELS, IMAGE_BATCH_UPLOAD_FAILURE_CODE_TOO_MANY_PIXELS",
        "SAVE_FAILED, IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED",
        "DUPLICATE_FILE_NAME, IMAGE_BATCH_UPLOAD_FAILURE_CODE_DUPLICATE_FILE_NAME",
        "HTTP_2XX, IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNKNOWN",
        "HTTP_3XX, IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNKNOWN",
        "HTTP_4XX, IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNKNOWN",
        "HTTP_5XX, IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNKNOWN",
        "HTTP_OTHER, IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNKNOWN",
        "TOO_MANY_REDIRECTS, IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNKNOWN",
        "INVALID_URL, IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNKNOWN",
        "EMPTY_BODY, IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNKNOWN",
        "TIMEOUT, IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNKNOWN",
        "SSL_ERROR, IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNKNOWN",
        "OTHER_EXCEPTION, IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNKNOWN",
    )
    fun `resolves each failure reason to its client failure code`(
        reason: BulkImageFailureReason,
        expected: ImageBatchUploadFailureCode,
    ) {
        assertThat(ImageBatchFailureCodeResolver.resolve(reason)).isEqualTo(expected)
    }
}
