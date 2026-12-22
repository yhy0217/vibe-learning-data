package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore.Companion.CATALOG_EXPIRATION_DAYS
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries.ChunkDownload
import com.faire.catalogs.bulk_products.service.AsyncExportCatalog
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver.ANNOTATED_FILE_NAME
import com.faire.catalogs.bulk_products.service.BulkProductExportItemState
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBrandBulkProductServiceLargeCatalogTest {

    private val brandToken: Token<BRAND> = "b_test".toToken()
    private val batchOperationToken: Token<BATCH_OPERATION> = "bat_test".toToken()
    private val chunkNumber = 0
    private val persistedDocumentId = "2026/05/19/bat_test/0"
    private val signedUrl = "https://s3.example.org/bucket/$persistedDocumentId"
    private val catalogErrorMessage = "Test failure"
    private val completedAt = DateTime(2026, 5, 19, 12, 0)

    private val transactor: Transactor = mockk()
    private val brandExportedCatalogFileStore: BrandExportedCatalogFileStore = mockk()

    private val service = RealBrandBulkProductService(
        bulkProductUploadPeteRecorder = mockk(relaxed = true),
        brandBulkProductExportSizeChecker = mockk(),
        sessionDataProvider = mockk(),
        bulkProductsExportGenerator = mockk(),
        bulkProductsValidationOnlyTemplateGenerator = mockk(),
        importRunFactory = mockk(),
        transactor = transactor,
        batchOperationFactory = mockk(),
        jobPublisher = mockk(),
        wireAdapter = mockk(),
        clock = mockk(),
        brandBulkProductsFileStore = mockk(),
        brandBulkProductImageFileStore = mockk(),
        settings = mockk(),
        entityLevelBulkProductImportRunLogIteratorFactory = mockk(),
        shopPreferencesFetcher = mockk(),
        brandExportedCatalogFileStore = brandExportedCatalogFileStore,
        brandCatalogLocaleKeyProvider = mockk(),
        actionScopedManuallySetBrandTokenForBulkUpload = mockk(),
        documentClassifier = mockk(),
        internalUserIdentityClient = mockk(),
        internalDocumentClient = mockk(),
        internalBrandCatalogUpdateRequisitionClient = mockk(),
        bulkProductImportRunSubmitter = mockk(relaxed = true),
        photoUploadsSaver = mockk(relaxed = true),
    )

    @Test
    fun `getLargeCatalogDownloadUri returns null when no chunk is persisted`() {
        every { transactor.callReplicaReadOnly<ChunkDownload?>(any()) } returns null

        val result = service.getLargeCatalogDownloadUri(brandToken, batchOperationToken, chunkNumber)

        assertThat(result).isNull()
    }

    @Test
    fun `getLargeCatalogDownloadUri returns signed URI named after the catalog chunk`() {
        every {
            transactor.callReplicaReadOnly<ChunkDownload?>(any())
        } returns ChunkDownload(persistedDocumentId, "${batchOperationToken.id}::$chunkNumber")
        every {
            brandExportedCatalogFileStore.getSignedDocumentUrl(persistedDocumentId, AsyncExportCatalog.getFileName(chunkNumber))
        } returns signedUrl.toHttpUrl()

        val result = service.getLargeCatalogDownloadUri(brandToken, batchOperationToken, chunkNumber)

        assertThat(result.toString()).startsWith(signedUrl)
    }

    @Test
    fun `getLargeCatalogDownloadUri names an annotated file export after the annotated file`() {
        every {
            transactor.callReplicaReadOnly<ChunkDownload?>(any())
        } returns ChunkDownload(persistedDocumentId, Token.generate<BULK_PRODUCT_IMPORT_RUN>().id)
        every {
            brandExportedCatalogFileStore.getSignedDocumentUrl(persistedDocumentId, ANNOTATED_FILE_NAME)
        } returns signedUrl.toHttpUrl()

        val result = service.getLargeCatalogDownloadUri(brandToken, batchOperationToken, chunkNumber)

        assertThat(result.toString()).startsWith(signedUrl)
    }

    @Test
    fun `getLargeCatalogExpiryTime returns null when batch operation item has an errorMessage`() {
        every {
            transactor.callReplicaReadOnly<List<BulkProductExportItemState>>(any())
        } returns listOf(BulkProductExportItemState(completedAt = completedAt, errorMessage = catalogErrorMessage))

        val result = service.getLargeCatalogExpiryTime(batchOperationToken)

        assertThat(result).isNull()
    }

    @Test
    fun `getLargeCatalogExpiryTime returns null when no batch operation items exist`() {
        every {
            transactor.callReplicaReadOnly<List<BulkProductExportItemState>>(any())
        } returns listOf()

        val result = service.getLargeCatalogExpiryTime(batchOperationToken)

        assertThat(result).isNull()
    }

    @Test
    fun `getLargeCatalogExpiryTime returns completedAt plus expiration window on success`() {
        every {
            transactor.callReplicaReadOnly<List<BulkProductExportItemState>>(any())
        } returns listOf(BulkProductExportItemState(completedAt = completedAt, errorMessage = null))

        val result = service.getLargeCatalogExpiryTime(batchOperationToken)

        assertThat(result).isEqualTo(completedAt.plusDays(CATALOG_EXPIRATION_DAYS))
    }
}
