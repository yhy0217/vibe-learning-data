package com.faire.catalogs.bulk_products.annotated_workbook

import com.amazonaws.AmazonServiceException
import com.faire.api.isBadRequest
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookExporter
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRunAnnotatedFileRequest
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val DOCUMENT_ID = "2026/10/05/run/abcde"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class AnnotatedWorkbookExporterTest {
    private val brandToken = Token.generate<BRAND>()

    private val settings: Settings = mockk {
        every { get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
    }

    private val brandBulkProductsFileStore: BrandBulkProductsFileStore = mockk {
        every { getObjectSizeInS3(DOCUMENT_ID) } throws AmazonServiceException("Slow Down")
    }

    private val exporter = AnnotatedWorkbookExporter(
        transactor = mockk(),
        settings = settings,
        clock = mockk(),
        brandBulkProductsFileStore = brandBulkProductsFileStore,
        brandCatalogLocaleKeyProvider = mockk(),
        bulkUploaderLocalizedStrings = mockk(),
        annotatedWorkbookLabelsProvider = mockk(),
        annotatedWorkbookOriginalDownloader = mockk(),
    )

    @Test
    fun `annotated file is unavailable when S3 fails to report the original`() {
        val run = BulkProductImportRun(
            token = Token.generate<BULK_PRODUCT_IMPORT_RUN>().id,
            documentId = DOCUMENT_ID,
            status = COMPLETE,
        )

        assertThat(exporter.isAvailable(brandToken, run)).isFalse()
    }

    @Test
    fun `request without row numbers, issue codes, or failedRowsOnly is rejected before loading the run`() {
        val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()

        assertThatThrownBy { exporter.export(brandToken, runToken, BulkProductImportRunAnnotatedFileRequest()) }.isBadRequest()
    }
}
