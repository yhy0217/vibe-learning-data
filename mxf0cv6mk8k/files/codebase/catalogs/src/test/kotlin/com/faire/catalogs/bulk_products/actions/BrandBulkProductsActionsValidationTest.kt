package com.faire.catalogs.bulk_products.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.api.isSessionException
import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedFileExport
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedFileExportScheduler
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookExporter
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsExport
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsExportScheduler
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsWriter
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductDocumentsAction
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductExportsAction
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductImagesAction
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductImportRunsAction
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductTemplatesAction
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductsRequestGuard
import com.faire.catalogs.bulk_products.endpoint.ProductBasedCollectionBulkAddProductsAction
import com.faire.catalogs.bulk_products.service.AsyncExportCatalog
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.BrandBulkProductService.XlsxStreamWriter
import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkProductExportBatchStatus
import com.faire.catalogs.bulk_products.service.BulkProductExportBatchSummary
import com.faire.catalogs.bulk_products.service.BulkProductExportBatchesFetcher
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKind
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver.ANNOTATED_FILE_NAME
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkStatus
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkSummary
import com.faire.catalogs.bulk_products.service.BulkProductExportContext
import com.faire.catalogs.bulk_products.service.ImageDownloadLimits
import com.faire.catalogs.bulk_products.service.PhotoUploadFile
import com.faire.catalogs.bulk_products.service.PhotoUploadFileResult
import com.faire.catalogs.bulk_products.service.SaveImageResult
import com.faire.catalogs.products.endpoint.SelectedProductTokensResolver
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.time.Clock
import com.faire.core.time.Clock.Companion.FAIRE_EPOCH
import com.faire.product_based_collections.ProductBasedCollectionSettings.ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117
import com.faire.proto.data.BatchedProductImportRunRequest
import com.faire.proto.data.BatchedProductImportRunRequest.ClassificationToDocumentTokens
import com.faire.proto.data.BulkProductExportBatch
import com.faire.proto.data.BulkProductExportBatchListResponse
import com.faire.proto.data.BulkProductExportRequest
import com.faire.proto.data.BulkProductExportResponse
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.BulkProductImportRun.Mode.MODE_UNKNOWN
import com.faire.proto.data.BulkProductImportRunAnnotatedFileRequest
import com.faire.proto.data.BulkProductImportRunDetails
import com.faire.proto.data.BulkUploadDocumentClassification.ETSY_TEMPLATE
import com.faire.proto.data.ImageBatchDeletionRequest
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_TOO_MANY_BYTES
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_TOO_MANY_PIXELS
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNSUPPORTED_FORMAT
import com.faire.proto.data.ImageBatchUploadResponse
import com.faire.proto.data.UserMilestone.BrandMilestone.PRODUCT_CSV_UPLOAD
import com.faire.proto.data.UserRole
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.ProductSelection
import com.faire.ratelimit.RateLimiter
import com.faire.ratelimit.RateLimiterFactory
import com.faire.retrofit.FakeCall
import com.faire.settings.Settings
import com.faire.users.InternalMilestoneServiceApi
import com.faire.users.internal_service.SetBrandMilestoneRequest
import com.faire.users.internal_service.SetBrandMilestoneResponse
import com.faire.webserver.ExtraMediaTypes
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import misk.web.Response
import misk.web.ResponseBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.MultipartReader
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.net.URI

private const val EXPIRED_REDIRECT_URL =
    "https://faire.example.com/brand-portal/my-shop/products/bulk-uploader?catalog_download_expired=true"
private const val DOWNLOAD_URI = "https://s3.example.org/bucket/key"
private const val IMAGE_MEDIA_TYPE = "image/jpeg"
private const val FAKE_FILE_CONTENT = "fake"
private const val REQUEST_CHUNK_NUMBER = 0
private const val DAYS_SINCE_EXPIRY = 10
private const val DAYS_UNTIL_EXPIRY = 1
private const val CHUNK_DOWNLOAD_URL = "https://faire.example.com/api/catalogs/brand/b_test/bulk-products/export/bat_test/0"
private const val FIRST_PRODUCT_NAME = "Apron"
private const val LAST_PRODUCT_NAME = "Zipper Pouch"
private const val COLLECTION_BULK_ADD_PRODUCTS_FILE_NAME = "faire-products-2026-12-02.xlsx"
private const val FILTER_QUERY = "holiday"
private const val TAG_TOKEN = "bpt_holiday"
private const val TAG_NAME = "Holiday"
private const val SELECTED_PRODUCT_COUNT = 3
private const val INVALID_IMPORT_MODE_MESSAGE = "Import mode must be COMMIT or DRY_RUN"
private const val HTTP_OK = 200
private const val HTTP_ACCEPTED = 202
private const val HTTP_MOVED_PERMANENTLY = 301
private const val HTTP_TEMPORARY_REDIRECT = 307
private const val HTTP_SERVICE_UNAVAILABLE = 503
private const val SAVED_IMAGE_FILE_NAME = "saved.jpg"
private const val UNSUPPORTED_IMAGE_FILE_NAME = "unsupported.gif"
private const val TOO_MANY_BYTES_IMAGE_FILE_NAME = "too-many-bytes.jpg"
private const val TOO_MANY_PIXELS_IMAGE_FILE_NAME = "too-many-pixels.jpg"
private const val UNSAVED_IMAGE_FILE_NAME = "unsaved.jpg"
private const val PHOTO_UPLOADS_OFF_MESSAGE = "Photo uploads are not enabled for this brand"
private val IMAGE_FAILURES = mapOf(
    UNSUPPORTED_IMAGE_FILE_NAME to BulkImageFailureReason.UNSUPPORTED_FORMAT,
    TOO_MANY_BYTES_IMAGE_FILE_NAME to BulkImageFailureReason.TOO_LARGE_BYTES,
    TOO_MANY_PIXELS_IMAGE_FILE_NAME to BulkImageFailureReason.TOO_LARGE_PIXELS,
    UNSAVED_IMAGE_FILE_NAME to BulkImageFailureReason.SAVE_FAILED,
)
private val FIXED_PAST_EXPIRY = DateTime(2026, 1, 1, 0, 0)
private val EXPORT_CREATED_AT = DateTime(2026, 5, 19, 12, 0)
private val EXPORT_COMPLETED_AT = EXPORT_CREATED_AT.plusHours(1)
private val EXPORT_EXPIRES_AT = EXPORT_CREATED_AT.plusDays(2)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductsActionsValidationTest {

    private val brandToken: Token<BRAND> = Token.generate()
    private val otherBrandToken: Token<BRAND> = Token.generate()
    private val brandUserToken: Token<USER> = Token.generate()
    private val employeeUserToken: Token<USER> = Token.generate()
    private val batchOperationToken: Token<BATCH_OPERATION> = Token.generate()
    private val unknownBatchOperationToken: Token<BATCH_OPERATION> = Token.generate()
    private val importRunToken: Token<BULK_PRODUCT_IMPORT_RUN> = Token.generate()
    private val documentToken: Token<DOCUMENT> = Token.generate()
    private val requisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION> = Token.generate()
    private val sessionDataProvider: SessionDataProvider = mockk(relaxed = true)
    private val brandBulkProductService: BrandBulkProductService = mockk()
    private val selectedProductTokensResolver: SelectedProductTokensResolver = mockk()
    private val clock: Clock = mockk(relaxed = true)
    private val rateLimiterFactory: RateLimiterFactory = mockk(relaxed = true)
    private val rateLimiter: RateLimiter = mockk(relaxed = true)
    private val capabilitiesClient: CapabilitiesClient = mockk(relaxed = true)
    private val urlFactoryBuilder: UrlFactory.Builder = mockk(relaxed = true)
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider = mockk(relaxed = true)
    private val internalMilestoneServiceApi: InternalMilestoneServiceApi = mockk()
    private val sessionData: SessionData = mockk(relaxed = true)
    private val bulkProductExportBatchesFetcher: BulkProductExportBatchesFetcher = mockk()
    private val annotatedWorkbookExporter: AnnotatedWorkbookExporter = mockk()
    private val annotatedFileExportScheduler: AnnotatedFileExportScheduler = mockk()
    private val settings: Settings = mockk()
    private val collectionBulkAddProductsWriter: CollectionBulkAddProductsWriter = mockk()
    private val collectionBulkAddProductsExportScheduler: CollectionBulkAddProductsExportScheduler = mockk()
    private val gson = Gson()

    private val requestGuard = BrandBulkProductsRequestGuard(
        sessionDataProvider = sessionDataProvider,
        rateLimiterFactory = rateLimiterFactory,
        capabilitiesClient = capabilitiesClient,
    )

    private val importRunsAction = BrandBulkProductImportRunsAction(
        brandBulkProductService = brandBulkProductService,
        requestGuard = requestGuard,
        annotatedWorkbookExporter = annotatedWorkbookExporter,
        annotatedFileExportScheduler = annotatedFileExportScheduler,
        internalMilestoneServiceApi = internalMilestoneServiceApi,
        gson = gson,
    )

    private val documentsAction = BrandBulkProductDocumentsAction(
        brandBulkProductService = brandBulkProductService,
        requestGuard = requestGuard,
        llmBulkUploadAndActionsExperiment = mockk(),
    )

    private val exportsAction = BrandBulkProductExportsAction(
        brandBulkProductService = brandBulkProductService,
        requestGuard = requestGuard,
        sessionDataProvider = sessionDataProvider,
        clock = clock,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        bulkProductExportBatchesFetcher = bulkProductExportBatchesFetcher,
        gson = gson,
        selectedProductTokensResolver = selectedProductTokensResolver,
    )

    private val imagesAction = BrandBulkProductImagesAction(
        brandBulkProductService = brandBulkProductService,
        requestGuard = requestGuard,
    )

    private val collectionBulkAddProductsAction = ProductBasedCollectionBulkAddProductsAction(
        requestGuard = requestGuard,
        settings = settings,
        collectionBulkAddProductsWriter = collectionBulkAddProductsWriter,
        collectionBulkAddProductsExportScheduler = collectionBulkAddProductsExportScheduler,
        clock = clock,
        gson = gson,
    )

    init {
        every { rateLimiterFactory.get(any()) } returns rateLimiter
        every { rateLimiter.tryAcquire(any<Token<*>>()) } returns true
        every { rateLimiter.tryAcquire(any<String>()) } returns true
        every { sessionDataProvider.getOrThrow() } returns sessionData
        every { sessionDataProvider.get() } returns sessionData
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = false) } returns mockk(relaxed = true) {
            every { largeCatalogExpiredRedirectPage(brandToken) } returns EXPIRED_REDIRECT_URL.toHttpUrl()
        }
        every { internalMilestoneServiceApi.setBrandMilestones(any()) } returns
            FakeCall.mockSuccess { SetBrandMilestoneResponse() }
    }

    @Test
    fun `createBatchedProductImportRun rejects brand user sending requisition-token`() {
        setupBrandSession()
        val request = BatchedProductImportRunRequest(
            documentTokens = listOf(documentToken.id),
            brandCatalogUpdateRequisitionToken = requisitionToken.id,
            classificationToDocumentTokens = listOf(
                ClassificationToDocumentTokens(
                    classification = ETSY_TEMPLATE,
                    documentTokens = listOf(documentToken.id),
                ),
            ),
        )

        assertThatThrownBy {
            documentsAction.createBatchedProductImportRun(
                requestBrandToken = brandToken.id,
                request = request,
            )
        }.isBadRequest("Brand users are not allowed to specify a brand catalog update requisition token")
    }

    @Test
    fun `createBulkProductImportRun rejects brand user sending requisition-token`() {
        setupBrandSession()

        assertThatThrownBy {
            importRunsAction.createBulkProductImportRun(
                requestBrandToken = brandToken.id,
                multipartReader = spreadsheetUpload(ExtraMediaTypes.APPLICATION_SPREADSHEET),
                brandCatalogUpdateRequisitionToken = requisitionToken,
                mode = null,
            )
        }.isBadRequest("Brand users are not allowed to specify a brand catalog update requisition token")
    }

    @Test
    fun `createBulkProductImportRun rejects non-spreadsheet media type`() {
        setupBrandSession()

        assertThatThrownBy {
            importRunsAction.createBulkProductImportRun(
                requestBrandToken = brandToken.id,
                multipartReader = spreadsheetUpload(IMAGE_MEDIA_TYPE),
                brandCatalogUpdateRequisitionToken = null,
                mode = null,
            )
        }.isBadRequest("Invalid file type: only .xlsx files are accepted")
    }

    @Test
    fun `updateBulkProductImportRun rejects non-spreadsheet media type`() {
        setupBrandSession()

        assertThatThrownBy {
            importRunsAction.updateBulkProductImportRun(
                requestBrandToken = brandToken.id,
                bulkProductImportRunTokenString = importRunToken.id,
                multipartReader = spreadsheetUpload(IMAGE_MEDIA_TYPE),
            )
        }.isBadRequest("Invalid file type: only .xlsx files are accepted")
    }

    @Test
    fun `createBulkProductImportRun rejects empty input stream when content-type valid`() {
        setupBrandSession()

        assertThatThrownBy {
            importRunsAction.createBulkProductImportRun(
                requestBrandToken = brandToken.id,
                multipartReader = emptyUpload(),
                brandCatalogUpdateRequisitionToken = null,
                mode = null,
            )
        }.isBadRequest("Missing required file stream")
    }

    @Test
    fun `createBulkProductImportRun forwards dry run mode`() {
        setupBrandSession()
        every {
            brandBulkProductService.createImportRun(
                brandToken = brandToken,
                userToken = brandUserToken,
                inputStream = any(),
                importType = BULK_UPLOADER,
                brandCatalogUpdateRequisitionToken = null,
                mode = DRY_RUN,
            )
        } returns BulkProductImportRun(token = importRunToken.id)

        val response = importRunsAction.createBulkProductImportRun(
            requestBrandToken = brandToken.id,
            multipartReader = spreadsheetUpload(ExtraMediaTypes.APPLICATION_SPREADSHEET),
            brandCatalogUpdateRequisitionToken = null,
            mode = DRY_RUN,
        )

        assertThat(response.run!!.token).isEqualTo(importRunToken.id)
    }

    @Test
    fun `createBulkProductImportRun defaults to commit mode`() {
        setupBrandSession()
        every {
            brandBulkProductService.createImportRun(
                brandToken = brandToken,
                userToken = brandUserToken,
                inputStream = any(),
                importType = BULK_UPLOADER,
                brandCatalogUpdateRequisitionToken = null,
                mode = COMMIT,
            )
        } returns BulkProductImportRun(token = importRunToken.id)

        val response = importRunsAction.createBulkProductImportRun(
            requestBrandToken = brandToken.id,
            multipartReader = spreadsheetUpload(ExtraMediaTypes.APPLICATION_SPREADSHEET),
            brandCatalogUpdateRequisitionToken = null,
            mode = null,
        )

        assertThat(response.run!!.token).isEqualTo(importRunToken.id)
    }

    @Test
    fun `createBulkProductImportRun rejects unknown mode`() {
        setupBrandSession()

        assertThatThrownBy {
            importRunsAction.createBulkProductImportRun(
                requestBrandToken = brandToken.id,
                multipartReader = spreadsheetUpload(ExtraMediaTypes.APPLICATION_SPREADSHEET),
                brandCatalogUpdateRequisitionToken = null,
                mode = MODE_UNKNOWN,
            )
        }.isBadRequest(INVALID_IMPORT_MODE_MESSAGE)
    }

    @Test
    fun `submitBulkImportRun rejects unknown mode`() {
        setupBrandSession()

        assertThatThrownBy {
            importRunsAction.submitBulkImportRun(
                requestBrandToken = brandToken.id,
                bulkProductImportRunTokenString = importRunToken.id,
                mode = MODE_UNKNOWN,
            )
        }.isBadRequest(INVALID_IMPORT_MODE_MESSAGE)
    }

    @Test
    fun `submitBulkImportRun forwards dry run mode`() {
        setupBrandSession()
        stubSubmitRun(mode = DRY_RUN)

        val response = importRunsAction.submitBulkImportRun(
            requestBrandToken = brandToken.id,
            bulkProductImportRunTokenString = importRunToken.id,
            mode = DRY_RUN,
        )

        assertThat(response.runDetails).isEqualTo(BulkProductImportRunDetails())
    }

    @Test
    fun `submitBulkImportRun records the product csv upload milestone for the request brand`() {
        setupBrandSession()
        stubSubmitRun(mode = null)

        importRunsAction.submitBulkImportRun(
            requestBrandToken = brandToken.id,
            bulkProductImportRunTokenString = importRunToken.id,
            mode = null,
        )

        verify(exactly = 1) {
            internalMilestoneServiceApi.setBrandMilestones(
                SetBrandMilestoneRequest(
                    brandMilestones = listOf(
                        SetBrandMilestoneRequest.BrandMilestonePair(
                            brandToken = brandToken.id,
                            brandMilestone = PRODUCT_CSV_UPLOAD,
                        ),
                    ),
                ),
            )
        }
        verify(exactly = 0) { internalMilestoneServiceApi.setMilestone(any()) }
    }

    @Test
    fun `submitBulkImportRun returns run details when recording the milestone fails`() {
        setupBrandSession()
        stubSubmitRun(mode = null)
        every { internalMilestoneServiceApi.setBrandMilestones(any()) } returns
            FakeCall.mockError(HTTP_SERVICE_UNAVAILABLE) { "Service Unavailable" }

        val response = importRunsAction.submitBulkImportRun(
            requestBrandToken = brandToken.id,
            bulkProductImportRunTokenString = importRunToken.id,
            mode = null,
        )

        assertThat(response.runDetails).isEqualTo(BulkProductImportRunDetails())
    }

    @Test
    fun `downloadLargeExportCatalog returns 404 when service returns null download URI`() {
        setupBrandSession()
        every {
            brandBulkProductService.getLargeCatalogDownloadUri(
                brandToken = brandToken,
                batchOperationToken = unknownBatchOperationToken,
                chunkNumber = REQUEST_CHUNK_NUMBER,
            )
        } returns null

        assertThatThrownBy {
            exportsAction.downloadLargeExportCatalog(
                requestBrandToken = brandToken.id,
                requestBatchOperationToken = unknownBatchOperationToken.id,
                requestChunkNumber = REQUEST_CHUNK_NUMBER,
            )
        }.isNotFound()
    }

    @Test
    fun `exportBrandProducts exports the products in a selection`() {
        setupBrandSession()
        val selectedProductToken = Token.generate<PRODUCT>()
        val selection = ProductSelection(includedProductTokens = listOf(selectedProductToken.id))
        every {
            selectedProductTokensResolver.getSelectedProductTokens(brandToken, selection)
        } returns listOf(selectedProductToken)
        every {
            brandBulkProductService.exportProducts(brandToken, brandUserToken, any(), any())
        } returns BrandBulkProductService.ProductExportResponse.Asynchronous(batchOperationToken)

        exportsAction.exportBrandProducts(
            requestBrandToken = brandToken.id,
            productExportRequest = BulkProductExportRequest(selection = selection),
        )

        verify(exactly = 1) {
            brandBulkProductService.exportProducts(
                brandToken,
                brandUserToken,
                match { it.productTokens == listOf(selectedProductToken) },
                any(),
            )
        }
    }

    @Test
    fun `downloadLargeExportCatalog redirects to expired-catalog page when expiry time is null`() {
        setupBrandSession()
        every {
            brandBulkProductService.getLargeCatalogDownloadUri(
                brandToken = brandToken,
                batchOperationToken = batchOperationToken,
                chunkNumber = REQUEST_CHUNK_NUMBER,
            )
        } returns URI.create(DOWNLOAD_URI)
        every { brandBulkProductService.getLargeCatalogExpiryTime(batchOperationToken) } returns null
        every { clock.currentDateTime() } returns FAIRE_EPOCH

        val response = exportsAction.downloadLargeExportCatalog(
            requestBrandToken = brandToken.id,
            requestBatchOperationToken = batchOperationToken.id,
            requestChunkNumber = REQUEST_CHUNK_NUMBER,
        )

        assertThat(response.statusCode).isEqualTo(HTTP_MOVED_PERMANENTLY)
        assertThat(response.headers["Location"]).isEqualTo(EXPIRED_REDIRECT_URL)
    }

    @Test
    fun `downloadLargeExportCatalog redirects to expired-catalog page when expiry time is past clock`() {
        setupBrandSession()
        every {
            brandBulkProductService.getLargeCatalogDownloadUri(
                brandToken = brandToken,
                batchOperationToken = batchOperationToken,
                chunkNumber = REQUEST_CHUNK_NUMBER,
            )
        } returns URI.create(DOWNLOAD_URI)
        val now = FIXED_PAST_EXPIRY.plusDays(DAYS_SINCE_EXPIRY)
        every { brandBulkProductService.getLargeCatalogExpiryTime(batchOperationToken) } returns FIXED_PAST_EXPIRY
        every { clock.currentDateTime() } returns now

        val response = exportsAction.downloadLargeExportCatalog(
            requestBrandToken = brandToken.id,
            requestBatchOperationToken = batchOperationToken.id,
            requestChunkNumber = REQUEST_CHUNK_NUMBER,
        )

        assertThat(response.statusCode).isEqualTo(HTTP_MOVED_PERMANENTLY)
        assertThat(response.headers["Location"]).isEqualTo(EXPIRED_REDIRECT_URL)
    }

    @Test
    fun `downloadLargeExportCatalog redirects to download URI when chunk exists and is fresh`() {
        setupBrandSession()
        val uri = URI.create(DOWNLOAD_URI)
        every {
            brandBulkProductService.getLargeCatalogDownloadUri(
                brandToken = brandToken,
                batchOperationToken = batchOperationToken,
                chunkNumber = REQUEST_CHUNK_NUMBER,
            )
        } returns uri
        val now = FAIRE_EPOCH
        every { brandBulkProductService.getLargeCatalogExpiryTime(batchOperationToken) } returns now.plusDays(DAYS_UNTIL_EXPIRY)
        every { clock.currentDateTime() } returns now

        val response = exportsAction.downloadLargeExportCatalog(
            requestBrandToken = brandToken.id,
            requestBatchOperationToken = batchOperationToken.id,
            requestChunkNumber = REQUEST_CHUNK_NUMBER,
        )

        assertThat(response.statusCode).isEqualTo(HTTP_TEMPORARY_REDIRECT)
        assertThat(response.headers["Location"]).isEqualTo(uri.toString())
    }

    @Test
    fun `downloadLargeExportCatalog allows employee session to access another brand`() {
        setupEmployeeSession()
        val uri = URI.create(DOWNLOAD_URI)
        every {
            brandBulkProductService.getLargeCatalogDownloadUri(
                brandToken = otherBrandToken,
                batchOperationToken = batchOperationToken,
                chunkNumber = REQUEST_CHUNK_NUMBER,
            )
        } returns uri
        val now = FAIRE_EPOCH
        every { brandBulkProductService.getLargeCatalogExpiryTime(batchOperationToken) } returns now.plusDays(DAYS_UNTIL_EXPIRY)
        every { clock.currentDateTime() } returns now

        val response = exportsAction.downloadLargeExportCatalog(
            requestBrandToken = otherBrandToken.id,
            requestBatchOperationToken = batchOperationToken.id,
            requestChunkNumber = REQUEST_CHUNK_NUMBER,
        )

        assertThat(response.statusCode).isEqualTo(HTTP_TEMPORARY_REDIRECT)
        assertThat(response.headers["Location"]).isEqualTo(uri.toString())
    }

    @Test
    fun `listBulkProductExportBatches maps the requested brand's batches with non-web chunk download links`() {
        setupBrandSession()
        every { bulkProductExportBatchesFetcher.fetch(brandToken) } returns listOf(
            exportBatchSummary(
                status = BulkProductExportBatchStatus.COMPLETED,
                chunkStatus = BulkProductExportChunkStatus.SUCCEEDED,
            ),
        )
        every {
            urlFactoryBuilder.build(viewOnTheWeb = false, alwaysIncludeLoginToken = false)
        } returns mockk(relaxed = true) {
            every {
                catalogsBrandDownloadCatalogChunk(brandToken, batchOperationToken, REQUEST_CHUNK_NUMBER)
            } returns CHUNK_DOWNLOAD_URL.toHttpUrl()
        }

        val response = exportsAction.listBulkProductExportBatches(requestBrandToken = brandToken.id)

        assertThat(response).isEqualTo(
            BulkProductExportBatchListResponse(
                batches = listOf(
                    BulkProductExportBatch(
                        batchOperationToken = batchOperationToken.id,
                        status = BulkProductExportBatch.Status.COMPLETED,
                        createdAt = EXPORT_CREATED_AT.millis,
                        completedAt = EXPORT_COMPLETED_AT.millis,
                        expiresAt = EXPORT_EXPIRES_AT.millis,
                        requestedByUserToken = brandUserToken.id,
                        chunks = listOf(
                            BulkProductExportBatch.Chunk(
                                chunkNumber = REQUEST_CHUNK_NUMBER,
                                status = BulkProductExportBatch.Chunk.Status.SUCCEEDED,
                                fileName = AsyncExportCatalog.getFileName(REQUEST_CHUNK_NUMBER),
                                downloadUrl = CHUNK_DOWNLOAD_URL,
                                firstProductName = FIRST_PRODUCT_NAME,
                                lastProductName = LAST_PRODUCT_NAME,
                            ),
                        ),
                        type = BulkProductExportBatch.Type.CATALOG,
                    ),
                ),
            ),
        )
    }

    @ParameterizedTest
    @EnumSource(BulkProductExportBatchStatus::class)
    fun `listBulkProductExportBatches maps every batch status to the proto status of the same name`(
        status: BulkProductExportBatchStatus,
    ) {
        setupBrandSession()
        every { bulkProductExportBatchesFetcher.fetch(brandToken) } returns listOf(
            exportBatchSummary(status = status, chunkStatus = BulkProductExportChunkStatus.PENDING),
        )

        val batch = exportsAction.listBulkProductExportBatches(requestBrandToken = brandToken.id).batches.single()

        assertThat(batch.status!!.name).isEqualTo(status.name)
    }

    @ParameterizedTest
    @EnumSource(BulkProductExportChunkStatus::class)
    fun `listBulkProductExportBatches maps every chunk status to the proto status of the same name`(
        chunkStatus: BulkProductExportChunkStatus,
    ) {
        setupBrandSession()
        every { bulkProductExportBatchesFetcher.fetch(brandToken) } returns listOf(
            exportBatchSummary(status = BulkProductExportBatchStatus.IN_PROGRESS, chunkStatus = chunkStatus),
        )

        val chunk = exportsAction.listBulkProductExportBatches(requestBrandToken = brandToken.id).batches.single().chunks.single()

        assertThat(chunk.status!!.name).isEqualTo(chunkStatus.name)
    }

    @Test
    fun `getValidationOnlyTemplate serves any brand token to any user since the endpoint is intentionally public`() {
        val unknownBrandToken = "b_fake_brand_token"
        every {
            brandBulkProductService.createValidationOnlyBulkImportTemplate(unknownBrandToken.toToken())
        } returns XlsxStreamWriter { it.write(FAKE_FILE_CONTENT.toByteArray()) }
        val method = BrandBulkProductTemplatesAction::class.java.declaredMethods
            .single { it.name == "getValidationOnlyTemplate" }

        val templatesAction = BrandBulkProductTemplatesAction(
            brandBulkProductService = brandBulkProductService,
            requestGuard = requestGuard,
        )

        val response = templatesAction.getValidationOnlyTemplate(unknownBrandToken)

        assertThat(response.statusCode).isEqualTo(HTTP_OK)
        assertThat(method.getAnnotation(UserSession::class.java).allowedRoles).containsExactly(UserRole.ALL)
        assertThat(method.getAnnotation(RequiredCapabilities::class.java)).isNull()
        verify(exactly = 0) { sessionDataProvider.getOrThrow() }
    }

    @Test
    fun `downloadLargeExportCatalog requires the import run capability like the other export endpoints`() {
        val method = BrandBulkProductExportsAction::class.java.declaredMethods.single { it.name == "downloadLargeExportCatalog" }

        assertThat(method.getAnnotation(RequiredCapabilities::class.java)?.requiredCapabilities)
            .containsExactly(CapabilityEnum.VIEW_BULK_PRODUCT_IMPORT_RUNS)
    }

    @Test
    fun `listBulkProductExportBatches maps an annotated file export with its run and no product names`() {
        setupBrandSession()
        every { bulkProductExportBatchesFetcher.fetch(brandToken) } returns listOf(
            exportBatchSummary(
                status = BulkProductExportBatchStatus.COMPLETED,
                chunkStatus = BulkProductExportChunkStatus.SUCCEEDED,
            ).copy(
                kind = BulkProductExportChunkKind.ANNOTATED_FILE,
                bulkProductImportRunToken = importRunToken,
                chunks = listOf(
                    BulkProductExportChunkSummary(
                        chunkNumber = REQUEST_CHUNK_NUMBER,
                        status = BulkProductExportChunkStatus.SUCCEEDED,
                        fileName = ANNOTATED_FILE_NAME,
                        startingKey = null,
                        endingKey = null,
                    ),
                ),
            ),
        )

        val batch = exportsAction.listBulkProductExportBatches(requestBrandToken = brandToken.id).batches.single()

        with(batch) {
            assertThat(type).isEqualTo(BulkProductExportBatch.Type.ANNOTATED_FILE)
            assertThat(bulkProductImportRunToken).isEqualTo(importRunToken.id)
            assertThat(chunks.single().fileName).isEqualTo(ANNOTATED_FILE_NAME)
            assertThat(chunks.single().firstProductName).isNull()
            assertThat(chunks.single().lastProductName).isNull()
        }
    }

    @Test
    fun `listBulkProductExportBatches maps a bulk add products export with its file name and no product names`() {
        setupBrandSession()
        every { bulkProductExportBatchesFetcher.fetch(brandToken) } returns listOf(
            exportBatchSummary(
                status = BulkProductExportBatchStatus.COMPLETED,
                chunkStatus = BulkProductExportChunkStatus.SUCCEEDED,
            ).copy(
                kind = BulkProductExportChunkKind.COLLECTION_BULK_ADD_PRODUCTS,
                chunks = listOf(
                    BulkProductExportChunkSummary(
                        chunkNumber = REQUEST_CHUNK_NUMBER,
                        status = BulkProductExportChunkStatus.SUCCEEDED,
                        fileName = COLLECTION_BULK_ADD_PRODUCTS_FILE_NAME,
                        startingKey = null,
                        endingKey = null,
                    ),
                ),
            ),
        )

        val batch = exportsAction.listBulkProductExportBatches(requestBrandToken = brandToken.id).batches.single()

        with(batch) {
            assertThat(type).isEqualTo(BulkProductExportBatch.Type.COLLECTION_BULK_ADD_PRODUCTS)
            assertThat(bulkProductImportRunToken).isNull()
            assertThat(chunks.single().fileName).isEqualTo(COLLECTION_BULK_ADD_PRODUCTS_FILE_NAME)
            assertThat(chunks.single().firstProductName).isNull()
            assertThat(chunks.single().lastProductName).isNull()
        }
    }

    @Test
    fun `listBulkProductExportBatches maps each recorded context with the scope its contents imply`() {
        setupBrandSession()
        val productFilters = BrandProductsFilterRequest(query = FILTER_QUERY)
        val filterTokenLabels = mapOf(TAG_TOKEN to TAG_NAME)
        val batch = exportBatchSummary(BulkProductExportBatchStatus.COMPLETED, BulkProductExportChunkStatus.SUCCEEDED)
        every { bulkProductExportBatchesFetcher.fetch(brandToken) } returns listOf(
            batch.copy(
                context = BulkProductExportContext(
                    includeUnpublished = false,
                    selectedProductCount = null,
                    productFilters = null,
                    filterTokenLabels = mapOf(),
                ),
            ),
            batch.copy(
                context = BulkProductExportContext(
                    includeUnpublished = true,
                    selectedProductCount = null,
                    productFilters = productFilters,
                    filterTokenLabels = filterTokenLabels,
                ),
            ),
            batch.copy(
                context = BulkProductExportContext(
                    includeUnpublished = true,
                    selectedProductCount = SELECTED_PRODUCT_COUNT,
                    productFilters = null,
                    filterTokenLabels = mapOf(),
                ),
            ),
        )

        val contexts = exportsAction.listBulkProductExportBatches(requestBrandToken = brandToken.id).batches.map { it.context }

        assertThat(contexts).containsExactly(
            BulkProductExportBatch.Context(scope = BulkProductExportBatch.Context.Scope.ALL, includeUnpublished = false),
            BulkProductExportBatch.Context(
                scope = BulkProductExportBatch.Context.Scope.FILTERED,
                includeUnpublished = true,
                productFilters = productFilters,
                filterTokenLabels = filterTokenLabels,
            ),
            BulkProductExportBatch.Context(
                scope = BulkProductExportBatch.Context.Scope.SELECTED,
                includeUnpublished = true,
                selectedProductCount = SELECTED_PRODUCT_COUNT,
            ),
        )
    }

    @Test
    fun `downloadAnnotatedFile accepts a file over the size guard and schedules the email`() {
        setupBrandSession()
        val request = BulkProductImportRunAnnotatedFileRequest()
        every { annotatedWorkbookExporter.export(brandToken, importRunToken, request) } returns AnnotatedFileExport.TooLarge
        every {
            annotatedFileExportScheduler.schedule(brandToken, brandUserToken, importRunToken, request)
        } returns batchOperationToken

        val response = importRunsAction.downloadAnnotatedFile(brandToken.id, importRunToken.id, request)

        assertThat(response.statusCode).isEqualTo(HTTP_ACCEPTED)
        assertThat(response.bodyString()).isEqualTo(gson.toJson(BulkProductExportResponse(batchOperationToken = batchOperationToken.id)))
    }

    @Test
    fun `downloadAnnotatedFile streams a file within the size guard`() {
        setupBrandSession()
        val request = BulkProductImportRunAnnotatedFileRequest()
        every {
            annotatedWorkbookExporter.export(brandToken, importRunToken, request)
        } returns AnnotatedFileExport.Generated(FAKE_FILE_CONTENT.toByteArray())

        val response = importRunsAction.downloadAnnotatedFile(brandToken.id, importRunToken.id, request)

        assertThat(response.statusCode).isEqualTo(HTTP_OK)
        assertThat(response.headers["Content-Disposition"])
            .isEqualTo("attachment; filename=\"$ANNOTATED_FILE_NAME\"")
    }

    @Test
    fun `downloadBulkAddProducts accepts a catalog over the row limit and schedules the email`() {
        setupBrandSession()
        every { settings.get(brandToken, ENABLE_BULK_ADD_PRODUCTS_TO_COLLECTIONS_261117) } returns true
        every {
            collectionBulkAddProductsWriter.write(brandToken)
        } returns CollectionBulkAddProductsExport.TooLarge
        every {
            collectionBulkAddProductsExportScheduler.schedule(brandToken, brandUserToken)
        } returns batchOperationToken

        val response = collectionBulkAddProductsAction.downloadBulkAddProducts(brandToken.id)

        assertThat(response.statusCode).isEqualTo(HTTP_ACCEPTED)
        assertThat(response.bodyString()).isEqualTo(gson.toJson(BulkProductExportResponse(batchOperationToken = batchOperationToken.id)))
    }

    @Test
    fun `uploadImageBatch sets a failure code next to each failure message`() {
        setupBrandSession()
        stubSaveImage(SAVED_IMAGE_FILE_NAME, SaveImageResult.Success(SAVED_IMAGE_FILE_NAME))
        for (failure in IMAGE_FAILURES) {
            stubSaveImage(failure.key, imageError(failure.key, failure.value))
        }

        val response = imagesAction.uploadImageBatch(
            requestBrandToken = brandToken.id,
            bulkProductImportRunToken = importRunToken.id,
            multipartReader = imageUpload(listOf(SAVED_IMAGE_FILE_NAME) + IMAGE_FAILURES.keys),
        )

        assertThat(response).isEqualTo(
            ImageBatchUploadResponse(
                fileNameUploadSuccess = mapOf(SAVED_IMAGE_FILE_NAME to true) + IMAGE_FAILURES.mapValues { false },
                fileNameFailureMessages = IMAGE_FAILURES.mapValues { localizedImageError(it.key) },
                fileNameFailureCodes = mapOf(
                    UNSUPPORTED_IMAGE_FILE_NAME to IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNSUPPORTED_FORMAT,
                    TOO_MANY_BYTES_IMAGE_FILE_NAME to IMAGE_BATCH_UPLOAD_FAILURE_CODE_TOO_MANY_BYTES,
                    TOO_MANY_PIXELS_IMAGE_FILE_NAME to IMAGE_BATCH_UPLOAD_FAILURE_CODE_TOO_MANY_PIXELS,
                    UNSAVED_IMAGE_FILE_NAME to IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED,
                ),
            ),
        )
    }

    @Test
    fun `uploadImageBatch with a document token saves the photos in the document folder and answers per photo`() {
        setupBrandSession()
        var files = listOf<PhotoUploadFile>()
        every { brandBulkProductService.savePhotoUploads(brandToken, documentToken, any()) } answers {
            files = thirdArg()
            listOf(
                PhotoUploadFileResult(SAVED_IMAGE_FILE_NAME, SaveImageResult.Success(SAVED_IMAGE_FILE_NAME)),
                PhotoUploadFileResult(
                    TOO_MANY_BYTES_IMAGE_FILE_NAME,
                    imageError(TOO_MANY_BYTES_IMAGE_FILE_NAME, BulkImageFailureReason.TOO_LARGE_BYTES),
                ),
            )
        }

        val response = imagesAction.uploadImageBatch(
            requestBrandToken = brandToken.id,
            bulkProductImportRunToken = documentToken.id,
            multipartReader = imageUpload(listOf(SAVED_IMAGE_FILE_NAME, TOO_MANY_BYTES_IMAGE_FILE_NAME)),
        )

        assertThat(response).isEqualTo(
            ImageBatchUploadResponse(
                fileNameUploadSuccess = mapOf(SAVED_IMAGE_FILE_NAME to true, TOO_MANY_BYTES_IMAGE_FILE_NAME to false),
                fileNameFailureMessages = mapOf(
                    TOO_MANY_BYTES_IMAGE_FILE_NAME to localizedImageError(TOO_MANY_BYTES_IMAGE_FILE_NAME),
                ),
                fileNameFailureCodes = mapOf(
                    TOO_MANY_BYTES_IMAGE_FILE_NAME to IMAGE_BATCH_UPLOAD_FAILURE_CODE_TOO_MANY_BYTES,
                ),
            ),
        )
        assertThat(files.map { it.utf8FileName to it.bytes.decodeToString() }).containsExactly(
            SAVED_IMAGE_FILE_NAME to FAKE_FILE_CONTENT,
            TOO_MANY_BYTES_IMAGE_FILE_NAME to FAKE_FILE_CONTENT,
        )
        verify(exactly = 0) { brandBulkProductService.saveImage(any(), any(), any(), any()) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["café.jpg", "ŠpęçîÄł.jpeg"])
    fun `uploadImageBatch with a run token saves a non-ASCII photo and answers under the name sent`(fileName: String) {
        setupBrandSession()
        stubSaveImage(fileName, SaveImageResult.Success(fileName))

        val response = imagesAction.uploadImageBatch(
            requestBrandToken = brandToken.id,
            bulkProductImportRunToken = importRunToken.id,
            multipartReader = imageUpload(listOf(fileName)),
        )

        assertThat(response.fileNameUploadSuccess).isEqualTo(mapOf(fileName to true))
    }

    @ParameterizedTest
    @ValueSource(strings = ["café.jpg", "ŠpęçîÄł.jpeg"])
    fun `uploadImageBatch with a document token saves a non-ASCII photo under the name sent`(fileName: String) {
        setupBrandSession()
        var files = listOf<PhotoUploadFile>()
        every { brandBulkProductService.savePhotoUploads(brandToken, documentToken, any()) } answers {
            files = thirdArg()
            listOf(PhotoUploadFileResult(fileName, SaveImageResult.Success(fileName)))
        }

        val response = imagesAction.uploadImageBatch(
            requestBrandToken = brandToken.id,
            bulkProductImportRunToken = documentToken.id,
            multipartReader = imageUpload(listOf(fileName)),
        )

        assertThat(files.map { it.utf8FileName }).containsExactly(fileName)
        assertThat(response.fileNameUploadSuccess).isEqualTo(mapOf(fileName to true))
    }

    @ParameterizedTest
    @ValueSource(strings = ["d_a/../x", "d_a%2F..%2Fx", "d_a.b", "d_"])
    fun `uploadImageBatch with a document path value the shared rules reject is a bad request and saves nothing`(
        rawPathToken: String,
    ) {
        setupBrandSession()

        assertThatThrownBy {
            imagesAction.uploadImageBatch(
                requestBrandToken = brandToken.id,
                bulkProductImportRunToken = rawPathToken,
                multipartReader = imageUpload(listOf(SAVED_IMAGE_FILE_NAME)),
            )
        }.isBadRequest("Invalid document token")
        verify(exactly = 0) { brandBulkProductService.savePhotoUploads(any(), any(), any()) }
    }

    @Test
    fun `uploadImageBatch with a document token and more than 10 parts is a bad request and saves nothing`() {
        setupBrandSession()

        assertThatThrownBy {
            imagesAction.uploadImageBatch(
                requestBrandToken = brandToken.id,
                bulkProductImportRunToken = documentToken.id,
                multipartReader = imageUpload((0..10).map { "$it.jpg" }),
            )
        }.isBadRequest("Exceeded max images per batch. Please limit to 10 files per request")
        verify(exactly = 0) { brandBulkProductService.savePhotoUploads(any(), any(), any()) }
    }

    @Test
    fun `uploadImageBatch with a document token reads each part only up to one byte past the size limit`() {
        setupBrandSession()
        val maxSizeInBytes = ImageDownloadLimits.forExperiment(llmBulkUploadEnabled = true).maxSizeInBytes
        var files = listOf<PhotoUploadFile>()
        every { brandBulkProductService.savePhotoUploads(brandToken, documentToken, any()) } answers {
            files = thirdArg()
            listOf()
        }

        imagesAction.uploadImageBatch(
            requestBrandToken = brandToken.id,
            bulkProductImportRunToken = documentToken.id,
            multipartReader = imageUpload(listOf(SAVED_IMAGE_FILE_NAME), content = ByteArray(maxSizeInBytes + 2)),
        )

        assertThat(files.single().bytes.size).isEqualTo(maxSizeInBytes + 1)
    }

    @Test
    fun `uploadImageBatch with a document token from a session of another brand is denied and saves nothing`() {
        setupBrandSession()

        assertThatThrownBy {
            imagesAction.uploadImageBatch(
                requestBrandToken = otherBrandToken.id,
                bulkProductImportRunToken = documentToken.id,
                multipartReader = imageUpload(listOf(SAVED_IMAGE_FILE_NAME)),
            )
        }.isSessionException()
        verify(exactly = 0) { brandBulkProductService.savePhotoUploads(any(), any(), any()) }
    }

    @Test
    fun `uploadImageBatch with a document token answers with the service's bad request`() {
        setupBrandSession()
        every {
            brandBulkProductService.savePhotoUploads(brandToken, documentToken, any())
        } throws badRequest(PHOTO_UPLOADS_OFF_MESSAGE)

        assertThatThrownBy {
            imagesAction.uploadImageBatch(
                requestBrandToken = brandToken.id,
                bulkProductImportRunToken = documentToken.id,
                multipartReader = imageUpload(listOf(SAVED_IMAGE_FILE_NAME)),
            )
        }.isBadRequest(PHOTO_UPLOADS_OFF_MESSAGE)
    }

    @Test
    fun `deleteImageBatch with a document token is a bad request and deletes nothing`() {
        setupBrandSession()

        assertThatThrownBy {
            imagesAction.deleteImageBatch(
                requestBrandToken = brandToken.id,
                bulkProductImportRunToken = documentToken.id,
                request = ImageBatchDeletionRequest(filenames = listOf(SAVED_IMAGE_FILE_NAME)),
            )
        }.isBadRequest("Images can only be deleted from an import run")
        verify(exactly = 0) { brandBulkProductService.deleteImage(any(), any(), any()) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["p_abc", "bipr_x%2Fy", "bipr_x/../y", "bipr_"])
    fun `uploadImageBatch with a path value that is not a plain run token is a bad request and saves nothing`(
        rawPathToken: String,
    ) {
        setupBrandSession()

        assertThatThrownBy {
            imagesAction.uploadImageBatch(
                requestBrandToken = brandToken.id,
                bulkProductImportRunToken = rawPathToken,
                multipartReader = imageUpload(listOf(SAVED_IMAGE_FILE_NAME)),
            )
        }.isBadRequest("Invalid import run token")
        verify(exactly = 0) { brandBulkProductService.saveImage(any(), any(), any(), any()) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["p_abc", "bipr_x%2Fy", "bipr_x/../y", "bipr_"])
    fun `deleteImageBatch with a path value that is not a plain run token is a bad request and deletes nothing`(
        rawPathToken: String,
    ) {
        setupBrandSession()

        assertThatThrownBy {
            imagesAction.deleteImageBatch(
                requestBrandToken = brandToken.id,
                bulkProductImportRunToken = rawPathToken,
                request = ImageBatchDeletionRequest(filenames = listOf(SAVED_IMAGE_FILE_NAME)),
            )
        }.isBadRequest("Invalid import run token")
        verify(exactly = 0) { brandBulkProductService.deleteImage(any(), any(), any()) }
    }

    private fun stubSaveImage(fileName: String, result: SaveImageResult) {
        every { brandBulkProductService.saveImage(brandToken, importRunToken, fileName, any()) } returns result
    }

    private fun imageError(fileName: String, reason: BulkImageFailureReason): SaveImageResult.Error {
        return SaveImageResult.Error(
            error = BulkImportError(englishMessage = fileName, localizedMessage = localizedImageError(fileName)),
            reason = reason,
        )
    }

    private fun localizedImageError(fileName: String): String {
        return "$fileName could not be uploaded"
    }

    private fun imageUpload(fileNames: List<String>, content: ByteArray = FAKE_FILE_CONTENT.toByteArray()): MultipartReader {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
        for (fileName in fileNames) {
            body.addFormDataPart("files", fileName, content.toRequestBody(IMAGE_MEDIA_TYPE.toMediaType()))
        }
        return multipartReaderOf(body.build())
    }

    private fun exportBatchSummary(
        status: BulkProductExportBatchStatus,
        chunkStatus: BulkProductExportChunkStatus,
    ): BulkProductExportBatchSummary {
        return BulkProductExportBatchSummary(
            batchOperationToken = batchOperationToken,
            kind = BulkProductExportChunkKind.CATALOG,
            bulkProductImportRunToken = null,
            status = status,
            createdAt = EXPORT_CREATED_AT,
            completedAt = EXPORT_COMPLETED_AT,
            expiresAt = EXPORT_EXPIRES_AT,
            requestedByUserToken = brandUserToken,
            chunks = listOf(
                BulkProductExportChunkSummary(
                    chunkNumber = REQUEST_CHUNK_NUMBER,
                    status = chunkStatus,
                    fileName = AsyncExportCatalog.getFileName(REQUEST_CHUNK_NUMBER),
                    startingKey = FIRST_PRODUCT_NAME,
                    endingKey = LAST_PRODUCT_NAME,
                ),
            ),
            context = null,
        )
    }

    private fun stubSubmitRun(mode: BulkProductImportRun.Mode?) {
        every {
            brandBulkProductService.submitRunForAsyncImport(
                importRunToken = importRunToken,
                brandToken = brandToken,
                mode = mode,
            )
        } returns Unit
        every {
            brandBulkProductService.getBulkProductImportRunDetails(
                brandToken = brandToken,
                bulkProductImportRunToken = importRunToken,
            )
        } returns BulkProductImportRunDetails()
    }

    private fun setupBrandSession() {
        every { sessionData.userToken } returns brandUserToken
        every { sessionData.userTokenString } returns brandUserToken.id
        every { sessionData.isBrand } returns true
        every { sessionData.isUserOf(brandToken) } returns true
        every { capabilitiesClient.isFaireWorker(sessionData) } returns false
    }

    private fun setupEmployeeSession() {
        every { sessionData.userToken } returns employeeUserToken
        every { sessionData.userTokenString } returns employeeUserToken.id
        every { sessionData.isBrand } returns false
        every { sessionData.isUserOf(any()) } returns false
        every { capabilitiesClient.isFaireWorker(sessionData) } returns true
    }

    private fun spreadsheetUpload(mediaType: String): MultipartReader {
        return multipartReaderOf(
            MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", "products.xlsx", FAKE_FILE_CONTENT.toByteArray().toRequestBody(mediaType.toMediaType()))
                .build(),
        )
    }

    private fun emptyUpload(): MultipartReader {
        return multipartReaderOf(
            MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("other", "value")
                .build(),
        )
    }

    private fun multipartReaderOf(body: MultipartBody): MultipartReader {
        val buffer = Buffer()
        body.writeTo(buffer)
        return MultipartReader(buffer, body.boundary)
    }

    private fun Response<ResponseBody>.bodyString(): String {
        val buffer = Buffer()
        body.writeTo(buffer)
        return buffer.readUtf8()
    }
}
