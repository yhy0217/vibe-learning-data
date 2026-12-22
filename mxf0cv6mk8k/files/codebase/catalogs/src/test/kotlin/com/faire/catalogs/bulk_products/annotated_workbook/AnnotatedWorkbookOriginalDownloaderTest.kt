package com.faire.catalogs.bulk_products.annotated_workbook

import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookOriginalDownloader
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val DOCUMENT_ID = "2026/10/05/run/abcde"
private const val ORIGINAL_SIZE = 42L

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class AnnotatedWorkbookOriginalDownloaderTest {
    private val brandBulkProductsFileStore: BrandBulkProductsFileStore = mockk()

    private val downloader = AnnotatedWorkbookOriginalDownloader(brandBulkProductsFileStore)

    @Test
    fun `downloaded original is returned`() {
        val original = byteArrayOf(1, 2, 3)
        every { brandBulkProductsFileStore.getFromS3(DOCUMENT_ID, any()) } returns original.inputStream()

        assertThat(downloader.download(DOCUMENT_ID)).isEqualTo(original)
    }

    @Test
    fun `original that expired before the download is reported as missing`() {
        every { brandBulkProductsFileStore.getFromS3(DOCUMENT_ID, any()) } returns null
        every { brandBulkProductsFileStore.getObjectSizeInS3(DOCUMENT_ID) } returns null

        assertThat(downloader.download(DOCUMENT_ID)).isNull()
    }

    @Test
    fun `failed download of an original that still exists is an error`() {
        every { brandBulkProductsFileStore.getFromS3(DOCUMENT_ID, any()) } returns null
        every { brandBulkProductsFileStore.getObjectSizeInS3(DOCUMENT_ID) } returns ORIGINAL_SIZE

        assertThatThrownBy { downloader.download(DOCUMENT_ID) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("Could not download the original upload $DOCUMENT_ID")
    }
}
