package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator.ImageValidationResult
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.SimpleImageInfo
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream

private const val BYTES_PER_MB = 1024 * 1024
private const val TWO_MB_IN_BYTES = 2 * BYTES_PER_MB
private const val ONE_MB_IN_BYTES = BYTES_PER_MB

private val ONE_PIXEL_GIF = gifOfWidth(lowByte = 1, highByte = 0)
private val MAX_WIDTH_GIF = gifOfWidth(lowByte = 0xE0.toByte(), highByte = 0x2E)
private val TOO_WIDE_GIF = gifOfWidth(lowByte = 0xE1.toByte(), highByte = 0x2E)
private val HEIC_HEADER = byteArrayOf(0, 0, 0, 0x18) + "ftypheic".toByteArray() + ByteArray(16)
private val LOSSY_WEBP = webp("VP8 ", byteArrayOf(0, 0, 0, 0x9D.toByte(), 0x01, 0x2A, 2, 0, 3, 0))
private val LOSSLESS_WEBP = webp("VP8L", byteArrayOf(0x2F, 1, 0x80.toByte(), 0, 0))
private val EXTENDED_WEBP = webp("VP8X", byteArrayOf(0, 0, 0, 0, 1, 0, 0, 2, 0, 0))

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductImageValidatorTest {
    private val validator = BulkProductImageValidator(FakeEnglishStringTranslator())

    @Test
    fun `rejects a file of exactly the limit as too large, naming the limit in MB`() {
        val result = validator.validateImageDimensionsAndSize(imageInfo(ONE_PIXEL_GIF), TWO_MB_IN_BYTES, TWO_MB_IN_BYTES)

        assertTooLarge(result, "This image file is too big. Use an image that is 2 MB or smaller.")
    }

    @Test
    fun `accepts a file one byte under the limit`() {
        val result = validator.validateImageDimensionsAndSize(imageInfo(ONE_PIXEL_GIF), TWO_MB_IN_BYTES - 1, TWO_MB_IN_BYTES)

        assertThat(result).isInstanceOf(ImageValidationResult.Success::class.java)
    }

    @Test
    fun `rejects a file under 2 MB when the call's limit is 1 MB, naming 1 MB`() {
        val result = validator.validateImageDimensionsAndSize(imageInfo(ONE_PIXEL_GIF), TWO_MB_IN_BYTES - 1, ONE_MB_IN_BYTES)

        assertTooLarge(result, "This image file is too big. Use an image that is 1 MB or smaller.")
    }

    @Test
    fun `accepts an image exactly 12,000 pixels wide`() {
        val result = validator.validateImageDimensionsAndSize(imageInfo(MAX_WIDTH_GIF), TWO_MB_IN_BYTES - 1, TWO_MB_IN_BYTES)

        assertThat(result).isInstanceOf(ImageValidationResult.Success::class.java)
    }

    @Test
    fun `rejects an image 12,001 pixels wide as too large in pixels`() {
        val result = validator.validateImageDimensionsAndSize(imageInfo(TOO_WIDE_GIF), TWO_MB_IN_BYTES - 1, TWO_MB_IN_BYTES)

        assertThat(result).isInstanceOfSatisfying(ImageValidationResult.Error::class.java) { error ->
            assertThat(error.reason).isEqualTo(BulkImageFailureReason.TOO_LARGE_PIXELS)
        }
    }

    @Test
    fun `rejects an unsupported format asking for a JPG or PNG when WebP is not mentioned`() {
        val result = validator.validateImageType(ByteArrayInputStream(HEIC_HEADER), mentionWebp = false)

        assertUnsupportedFormat(result, "This image format isn’t supported. Save the image as a JPG or PNG and upload again.")
    }

    @Test
    fun `rejects an unsupported format asking for a JPG, PNG or WebP when WebP is mentioned`() {
        val result = validator.validateImageType(ByteArrayInputStream(HEIC_HEADER), mentionWebp = true)

        assertUnsupportedFormat(
            result,
            "This image format isn’t supported. Save the image as a JPG, PNG, or WebP and upload again.",
        )
    }

    @Test
    fun `accepts a lossy WebP image and reads its dimensions`() {
        assertAcceptedAsWebp(LOSSY_WEBP)
    }

    @Test
    fun `accepts a lossless WebP image and reads its dimensions`() {
        assertAcceptedAsWebp(LOSSLESS_WEBP)
    }

    @Test
    fun `accepts an extended WebP image and reads its dimensions`() {
        assertAcceptedAsWebp(EXTENDED_WEBP)
    }

    private fun assertAcceptedAsWebp(webp: ByteArray) {
        val result = validator.validateImageType(ByteArrayInputStream(webp), mentionWebp = true)

        assertThat(result).isInstanceOfSatisfying(ImageValidationResult.Success::class.java) { success ->
            assertThat(success.simpleImageInfo.mimeType).isEqualTo("image/webp")
            assertThat(success.simpleImageInfo.width).isEqualTo(2)
            assertThat(success.simpleImageInfo.height).isEqualTo(3)
        }
    }

    private fun assertUnsupportedFormat(result: ImageValidationResult, expectedMessage: String) {
        assertThat(result).isInstanceOfSatisfying(ImageValidationResult.Error::class.java) { error ->
            assertThat(error.reason).isEqualTo(BulkImageFailureReason.UNSUPPORTED_FORMAT)
            assertThat(error.error.englishMessage).isEqualTo(expectedMessage)
        }
    }

    private fun assertTooLarge(result: ImageValidationResult, expectedMessage: String) {
        assertThat(result).isInstanceOfSatisfying(ImageValidationResult.Error::class.java) { error ->
            assertThat(error.reason).isEqualTo(BulkImageFailureReason.TOO_LARGE_BYTES)
            assertThat(error.error.englishMessage).isEqualTo(expectedMessage)
        }
    }

    private fun imageInfo(bytes: ByteArray): SimpleImageInfo {
        return SimpleImageInfo(ByteArrayInputStream(bytes))
    }
}

private fun gifOfWidth(lowByte: Byte, highByte: Byte): ByteArray {
    return "GIF89a".toByteArray() + byteArrayOf(lowByte, highByte, 1, 0)
}

private fun webp(chunkTag: String, chunkPayload: ByteArray): ByteArray {
    val chunkSize = byteArrayOf(chunkPayload.size.toByte(), 0, 0, 0)
    val riffSize = byteArrayOf((4 + 8 + chunkPayload.size).toByte(), 0, 0, 0)
    return "RIFF".toByteArray() + riffSize + "WEBP".toByteArray() + chunkTag.toByteArray() + chunkSize + chunkPayload
}
