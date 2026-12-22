package com.faire.catalogs.bulk_products.actions

import com.faire.catalogs.bulk_products.endpoint.BulkProductsMultipartParts
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.MultipartReader
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FILES_FIELD_NAME = "files"
private const val IMAGE_MEDIA_TYPE = "image/jpeg"
private const val LONG_CONTENT = "0123456789"
private const val SHORT_CONTENT = "abc"
private const val MAX_BYTES_PER_PART = 4L

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsMultipartPartsTest {
    @Test
    fun `a byte cap keeps at most that many bytes of each part and still reads the parts after it`() {
        val parts = BulkProductsMultipartParts.read(
            multipartReader = upload(LONG_CONTENT, SHORT_CONTENT),
            fieldName = FILES_FIELD_NAME,
            maxParts = 10,
            maxBytesPerPart = MAX_BYTES_PER_PART,
        )

        assertThat(parts.map { it.fileName to it.bytes.decodeToString() }).containsExactly(
            "0.jpg" to LONG_CONTENT.take(MAX_BYTES_PER_PART.toInt()),
            "1.jpg" to SHORT_CONTENT,
        )
    }

    @Test
    fun `without a byte cap each part is read whole`() {
        val parts = BulkProductsMultipartParts.read(
            multipartReader = upload(LONG_CONTENT),
            fieldName = FILES_FIELD_NAME,
            maxParts = 10,
        )

        assertThat(parts.single().bytes.decodeToString()).isEqualTo(LONG_CONTENT)
    }

    private fun upload(vararg contents: String): MultipartReader {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
        for ((index, content) in contents.withIndex()) {
            body.addFormDataPart(FILES_FIELD_NAME, "$index.jpg", content.toByteArray().toRequestBody(IMAGE_MEDIA_TYPE.toMediaType()))
        }
        val multipartBody = body.build()
        val buffer = Buffer()
        multipartBody.writeTo(buffer)
        return MultipartReader(buffer, multipartBody.boundary)
    }
}
