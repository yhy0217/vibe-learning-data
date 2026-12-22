package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.file_stores.BrandStagingImageFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator
import com.faire.catalogs.bulk_products.service.SaveImageResult
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BYTES_PER_MB = 1024 * 1024
private const val TEN_MB_IN_BYTES = 10 * BYTES_PER_MB
private const val FIFTY_MB_IN_BYTES = 50 * BYTES_PER_MB
private const val IMAGE_KEY = "photo.gif"

private val SMALL_GIF = ("GIF89a".toByteArray() + byteArrayOf(1, 0, 1, 0)).copyOf(64)
private val HEIC_HEADER = byteArrayOf(0, 0, 0, 0x18) + "ftypheic".toByteArray() + ByteArray(16)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductImageFileStoreSizeLimitTest {
    private val brandToken = Token.generate<BRAND>()
    private val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
    private val deletedKeys = mutableListOf<String>()
    private val brandStagingImageFileStore = mockk<BrandStagingImageFileStore> {
        every { delete(brandToken, any()) } answers { deletedKeys.add(secondArg()) }
    }

    @Test
    fun `rejects an uploaded file of exactly 10 MB naming 10 MB and deletes it when the experiment is off`() {
        val result = save(llmBulkUploadEnabled = false, sizeInBytes = TEN_MB_IN_BYTES)

        assertTooLarge(result, maxSizeInMb = 10)
        assertThat(deletedKeys).containsExactly("${importRunToken.id}/$IMAGE_KEY")
    }

    @Test
    fun `accepts an uploaded file one byte under 10 MB when the experiment is off`() {
        val result = save(llmBulkUploadEnabled = false, sizeInBytes = TEN_MB_IN_BYTES - 1)

        assertThat(result).isInstanceOf(SaveImageResult.Success::class.java)
    }

    @Test
    fun `accepts an uploaded file of 10 MB when the experiment is on`() {
        val result = save(llmBulkUploadEnabled = true, sizeInBytes = TEN_MB_IN_BYTES)

        assertThat(result).isInstanceOf(SaveImageResult.Success::class.java)
        assertThat(deletedKeys).isEmpty()
    }

    @Test
    fun `rejects an uploaded file of exactly 50 MB naming 50 MB when the experiment is on`() {
        val result = save(llmBulkUploadEnabled = true, sizeInBytes = FIFTY_MB_IN_BYTES)

        assertTooLarge(result, maxSizeInMb = 50)
    }

    @Test
    fun `accepts an uploaded file one byte under 50 MB when the experiment is on`() {
        val result = save(llmBulkUploadEnabled = true, sizeInBytes = FIFTY_MB_IN_BYTES - 1)

        assertThat(result).isInstanceOf(SaveImageResult.Success::class.java)
    }

    @Test
    fun `rejects an unsupported format asking for a JPG or PNG when the experiment is off`() {
        val result = save(llmBulkUploadEnabled = false, sizeInBytes = HEIC_HEADER.size, image = HEIC_HEADER)

        assertUnsupportedFormat(result, "This image format isn’t supported. Save the image as a JPG or PNG and upload again.")
    }

    @Test
    fun `rejects an unsupported format asking for a JPG, PNG or WebP when the experiment is on`() {
        val result = save(llmBulkUploadEnabled = true, sizeInBytes = HEIC_HEADER.size, image = HEIC_HEADER)

        assertUnsupportedFormat(
            result,
            "This image format isn’t supported. Save the image as a JPG, PNG, or WebP and upload again.",
        )
    }

    private fun save(llmBulkUploadEnabled: Boolean, sizeInBytes: Int, image: ByteArray = SMALL_GIF): SaveImageResult {
        every { brandStagingImageFileStore.save(brandToken, any(), any()) } returns sizeInBytes
        val stringTranslator = FakeEnglishStringTranslator()
        val fileStore = BrandBulkProductImageFileStore(
            brandStagingImageFileStore = brandStagingImageFileStore,
            bulkProductImageValidator = BulkProductImageValidator(stringTranslator),
            stringTranslator = stringTranslator,
            llmBulkUploadAndActionsExperiment = LlmBulkUploadAndActionsTestSupport.withLlmBulkUploadAndActions(
                brandToken,
                llmBulkUploadEnabled,
            ),
        )
        return fileStore.save(brandToken, importRunToken, IMAGE_KEY, image.inputStream())
    }

    private fun assertUnsupportedFormat(result: SaveImageResult, expectedMessage: String) {
        assertThat(result).isInstanceOfSatisfying(SaveImageResult.Error::class.java) { error ->
            assertThat(error.reason).isEqualTo(BulkImageFailureReason.UNSUPPORTED_FORMAT)
            assertThat(error.error.englishMessage).isEqualTo(expectedMessage)
        }
    }

    private fun assertTooLarge(result: SaveImageResult, maxSizeInMb: Int) {
        assertThat(result).isInstanceOfSatisfying(SaveImageResult.Error::class.java) { error ->
            assertThat(error.reason).isEqualTo(BulkImageFailureReason.TOO_LARGE_BYTES)
            assertThat(error.error.englishMessage)
                .isEqualTo("This image file is too big. Use an image that is $maxSizeInMb MB or smaller.")
        }
    }
}
