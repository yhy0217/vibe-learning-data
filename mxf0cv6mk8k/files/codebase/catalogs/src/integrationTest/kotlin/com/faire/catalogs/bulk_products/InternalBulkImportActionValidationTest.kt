package com.faire.catalogs.bulk_products

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.brand.catalog.client.FakeInternalBrandCatalogUpdateRequisitionServiceApi
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunErrorsResponse.BulkImportRunError.Severity.FILE_ERROR
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunErrorsResponse.BulkImportRunError.Severity.ROW_ERROR
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunResponse.Status
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_WORKATO_BULK_IMPORTS_260827
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductImportRunsAction
import com.faire.catalogs.bulk_products.endpoint.BulkProductsMultipartParts.INVALID_SPREADSHEET_TYPE_MESSAGE
import com.faire.catalogs.bulk_products.endpoint.BulkProductsMultipartParts.MISSING_SPREADSHEET_MESSAGE
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.internal_service.endpoint.InternalBulkImportAction
import com.faire.catalogs.bulk_products.internal_service.endpoint.InternalBulkImportAction.Companion.DUPLICATE_IMAGE_FILE_NAME_MESSAGE
import com.faire.catalogs.bulk_products.internal_service.endpoint.InternalBulkImportAction.Companion.IMPORT_RUN_RESULTS_NOT_READY_MESSAGE
import com.faire.catalogs.bulk_products.internal_service.endpoint.InternalBulkImportAction.Companion.MISSING_IMAGE_FILES_MESSAGE
import com.faire.catalogs.bulk_products.internal_service.endpoint.InternalBulkImportAction.Companion.MISSING_IMAGE_FILE_NAME_MESSAGE
import com.faire.catalogs.bulk_products.internal_service.endpoint.InternalBulkImportAction.Companion.NOT_A_STAGED_WORKATO_RUN_MESSAGE
import com.faire.catalogs.bulk_products.internal_service.endpoint.InternalBulkImportAction.Companion.NOT_A_WORKATO_RUN_MESSAGE
import com.faire.catalogs.bulk_products.internal_service.service.WorkatoImportRunRequisitionValidator.Companion.REQUISITION_NOT_FOUND_MESSAGE
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.GIFTestUtil
import com.faire.persistence.Transactor
import com.faire.proto.brand.catalog.BrandCatalogUpdateRequisition.State.IN_PROGRESS
import com.faire.proto.brand.catalog.BrandCatalogUpdateRequisition.Type.UPDATE_EXISTING_PRODUCTS
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_DUPLICATE_FILE_NAME
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_MISSING_FILE_NAME
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_TOO_MANY_BYTES
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.MultipartReader
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BLANKET = "Blanket"
private const val FIRST_PRODUCT_ROW_NUMBER = 4
private const val INVALID_PRODUCT_STATUS = "NotAStatus"
private const val MAX_IMAGE_SIZE_IN_BYTES = 10 * 1024 * 1024

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class InternalBulkImportActionValidationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var action: InternalBulkImportAction

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var internalBrandCatalogUpdateRequisitionServiceApi: FakeInternalBrandCatalogUpdateRequisitionServiceApi

    @Inject
    private lateinit var brandBulkProductImageFileStore: BrandBulkProductImageFileStore

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandUser: BrandUserTester

    private val cleanProductRow: Map<ProductColumnIdentifier, Any> = mapOf(
        STATUS_V2 to "Draft",
        PRODUCT_NAME to "Baby Yoda Robe",
        PRODUCT_TYPE to BLANKET,
        PRODUCT_DESCRIPTION to "Has furry collar",
    )

    @BeforeEach
    fun setUp() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(BLANKET)
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
        settingsMutator.writeSingleValue(ENABLE_WORKATO_BULK_IMPORTS_260827, true, brandUser.brandToken)
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false, brandUser.brandToken)
    }

    @Test
    fun `links the import run to an open update existing products requisition`() {
        val requisitionToken = Token.generate<BRAND_CATALOG_UPDATE_REQUISITION>()
        internalBrandCatalogUpdateRequisitionServiceApi.addRequisition(
            requisitionToken = requisitionToken,
            brandToken = brandUser.getBrandToken(),
            type = UPDATE_EXISTING_PRODUCTS,
            state = IN_PROGRESS,
        )

        val runToken = action.createBulkImportRun(brandUser.brandToken, requisitionToken.id).runToken!!.toToken<BULK_PRODUCT_IMPORT_RUN>()

        assertThat(findRun(runToken).brandCatalogUpdateRequisitionToken).isEqualTo(requisitionToken)
    }

    @Test
    fun `rejects an unknown requisition`() {
        assertThatThrownBy {
            action.createBulkImportRun(brandUser.brandToken, Token.generate<BRAND_CATALOG_UPDATE_REQUISITION>().id)
        }.isBadRequest(REQUISITION_NOT_FOUND_MESSAGE)
    }

    @Test
    fun `returns not found when the toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_WORKATO_BULK_IMPORTS_260827, false, brandUser.brandToken)

        assertThatThrownBy { action.createBulkImportRun(brandUser.brandToken, null) }.isNotFound()
    }

    @Test
    @RunJobs
    fun `validates repeatedly without writing and imports once`() {
        val runToken = createRun()
        putSheet(runToken, listOf(cleanProductRow.minus(PRODUCT_NAME)))
        action.validateBulkImportRun(brandUser.brandToken, runToken.id)
        testBulkProductSheetCreator.processImportRunOverview()

        assertThat(countBrandProducts()).isEqualTo(0)
        assertThat(findRun(runToken).status).isEqualTo(PENDING)
        assertThat(findRun(runToken).mode).isEqualTo(DRY_RUN)

        putSheet(runToken, listOf(cleanProductRow))
        action.validateBulkImportRun(brandUser.brandToken, runToken.id)
        testBulkProductSheetCreator.processImportRunOverview()

        assertThat(countBrandProducts()).isEqualTo(0)
        assertThat(findRun(runToken).status).isEqualTo(PENDING)
        assertThat(action.getBulkImportRunErrors(brandUser.brandToken, runToken.id).errors).isEmpty()

        action.importBulkImportRun(brandUser.brandToken, runToken.id)
        testBulkProductSheetCreator.processImportRunOverview()

        assertThat(countBrandProducts()).isEqualTo(1)
        assertThat(findRun(runToken).status).isEqualTo(COMPLETE)
        assertThat(findRun(runToken).mode).isEqualTo(COMMIT)
        with(action.getBulkImportRun(brandUser.brandToken, runToken.id)) {
            assertThat(status).isEqualTo(Status.COMPLETE)
            assertThat(summary!!.productsCreatedCount).isEqualTo(1L)
        }
        assertStagedRunMutationsRejected(runToken, includeSheetAndImages = false)
    }

    @Test
    @RunJobs
    fun `summary is absent until the overview exists and errors are collapsed english ranges`() {
        val runToken = createRun()
        putSheet(runToken, listOf("Product A", "Product B", "Product C").map { invalidStatusRow(it) })
        action.validateBulkImportRun(brandUser.brandToken, runToken.id)

        with(action.getBulkImportRun(brandUser.brandToken, runToken.id)) {
            assertThat(this.runToken).isEqualTo(runToken.id)
            assertThat(status).isEqualTo(Status.IN_PROGRESS)
            assertThat(summary).isNull()
        }
        assertThatThrownBy {
            action.getBulkImportRunErrors(brandUser.brandToken, runToken.id)
        }.isBadRequest(IMPORT_RUN_RESULTS_NOT_READY_MESSAGE)

        testBulkProductSheetCreator.processImportRunOverview()

        with(action.getBulkImportRunErrors(brandUser.brandToken, runToken.id).errors.single()) {
            assertThat(rowNumberStart).isEqualTo(FIRST_PRODUCT_ROW_NUMBER)
            assertThat(rowNumberEnd).isEqualTo(FIRST_PRODUCT_ROW_NUMBER + 2)
            assertThat(severity).isEqualTo(ROW_ERROR)
            assertThat(message).contains(INVALID_PRODUCT_STATUS)
        }
        with(action.getBulkImportRun(brandUser.brandToken, runToken.id)) {
            assertThat(status).isEqualTo(Status.COMPLETE)
            assertThat(summary!!.fileIsInvalid).isFalse()
            assertThat(summary!!.rowsWithErrorsCount).isEqualTo(3L)
            assertThat(summary!!.productsCreatedCount).isEqualTo(0L)
        }
    }

    @Test
    @RunJobs
    fun `a file-level failure maps to a file error`() {
        val runToken = createRun()
        action.updateBulkImportSheet(brandUser.brandToken, runToken.id, sheetUpload(ByteArray(0)))
        action.validateBulkImportRun(brandUser.brandToken, runToken.id)
        testBulkProductSheetCreator.processImportRunOverview()

        with(action.getBulkImportRunErrors(brandUser.brandToken, runToken.id).errors.single()) {
            assertThat(severity).isEqualTo(FILE_ERROR)
            assertThat(rowNumberStart).isNull()
            assertThat(rowNumberEnd).isNull()
        }
        assertThat(action.getBulkImportRun(brandUser.brandToken, runToken.id).summary!!.fileIsInvalid).isTrue()
    }

    @Test
    fun `rejects non-xlsx sheets and requests without a file part`() {
        val runToken = createRun()

        assertThatThrownBy {
            action.updateBulkImportSheet(brandUser.brandToken, runToken.id, sheetUpload("test".toByteArray(), "image/jpeg"))
        }.isBadRequest(INVALID_SPREADSHEET_TYPE_MESSAGE)
        assertThatThrownBy {
            action.updateBulkImportSheet(brandUser.brandToken, runToken.id, imageUpload(listOf("0.jpeg")))
        }.isBadRequest(MISSING_SPREADSHEET_MESSAGE)
    }

    @Test
    fun `rejects empty image batches and batches over the per-request cap`() {
        val runToken = createRun()

        assertThatThrownBy {
            action.uploadBulkImportImages(brandUser.brandToken, runToken.id, imageUpload(listOf()))
        }.isBadRequest(MISSING_IMAGE_FILES_MESSAGE)
        assertThatThrownBy {
            action.uploadBulkImportImages(brandUser.brandToken, runToken.id, imageUpload((0..10).map { "$it.jpeg" }))
        }.isBadRequest("Exceeded max images per batch. Please limit to 10 files per request")
        assertThat(findRun(runToken).uploadedImageCount).isEqualTo(0)
    }

    @Test
    fun `rejects duplicate normalized names and unnamed images in a batch`() {
        val runToken = createRun()

        val response = action.uploadBulkImportImages(
            brandUser.brandToken,
            runToken.id,
            imageUpload(listOf("Hero Image.jpg", "hero_image.jpg", null)),
        )

        assertThat(response.fileNameUploadSuccess).isEqualTo(
            mapOf("Hero Image.jpg" to true, "hero_image.jpg" to false, "missing-file-name-1" to false),
        )
        assertThat(response.fileNameFailureMessages).isEqualTo(
            mapOf(
                "hero_image.jpg" to DUPLICATE_IMAGE_FILE_NAME_MESSAGE,
                "missing-file-name-1" to MISSING_IMAGE_FILE_NAME_MESSAGE,
            ),
        )
        assertThat(response.fileNameFailureCodes).isEqualTo(
            mapOf(
                "hero_image.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_DUPLICATE_FILE_NAME,
                "missing-file-name-1" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_MISSING_FILE_NAME,
            ),
        )
        assertThat(findRun(runToken).uploadedImageCount).isEqualTo(1L)
        assertThat(brandBulkProductImageFileStore.getImageKeys(brandUser.getBrandToken(), runToken))
            .containsExactly("hero_image.jpg")
    }

    @Test
    fun `does not persist oversized images when LLM bulk upload is off`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, false, brandUser.brandToken)
        val runToken = createRun()

        val response = action.uploadBulkImportImages(
            brandUser.brandToken,
            runToken.id,
            imageUpload(listOf("large.jpeg"), GIFTestUtil.getInputStream(sizeInBytes = MAX_IMAGE_SIZE_IN_BYTES).readBytes()),
        )

        assertThat(response.fileNameUploadSuccess["large.jpeg"]).isFalse()
        assertThat(response.fileNameFailureMessages["large.jpeg"])
            .isEqualTo("This image file is too big. Use an image that is 10 MB or smaller.")
        assertThat(response.fileNameFailureCodes).isEqualTo(mapOf("large.jpeg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_TOO_MANY_BYTES))
        assertThat(brandBulkProductImageFileStore.getImageKeys(brandUser.getBrandToken(), runToken)).isEmpty()
        assertThat(findRun(runToken).uploadedImageCount).isEqualTo(0)
    }

    @Test
    fun `rejects brand-owned dry runs`() {
        val runToken = brandUser.action<BrandBulkProductImportRunsAction>().createBulkProductImportRun(
            requestBrandToken = brandUser.brandToken,
            brandCatalogUpdateRequisitionToken = null,
            mode = DRY_RUN,
            multipartReader = sheetUpload(productSheetBytes(listOf())),
        ).run!!.token!!.toToken<BULK_PRODUCT_IMPORT_RUN>()

        assertStagedRunMutationsRejected(runToken, includeSheetAndImages = true)
        assertThatThrownBy {
            action.getBulkImportRun(brandUser.brandToken, runToken.id)
        }.isBadRequest(NOT_A_WORKATO_RUN_MESSAGE)
        assertThatThrownBy {
            action.getBulkImportRunErrors(brandUser.brandToken, runToken.id)
        }.isBadRequest(NOT_A_WORKATO_RUN_MESSAGE)
    }

    @Test
    fun `rejects mutations on completed workato runs`() {
        val runToken = createRun()
        updateRunStatus(runToken, COMPLETE)

        assertStagedRunMutationsRejected(runToken, includeSheetAndImages = true)
    }

    private fun assertStagedRunMutationsRejected(
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        includeSheetAndImages: Boolean,
    ) {
        val sheetAndImageRoutes = listOf(
            { action.updateBulkImportSheet(brandUser.brandToken, runToken.id, sheetUpload(productSheetBytes(listOf()))) },
            { action.uploadBulkImportImages(brandUser.brandToken, runToken.id, imageUpload(listOf("0.jpeg"))) },
        )
        val submitRoutes = listOf(
            { action.validateBulkImportRun(brandUser.brandToken, runToken.id) },
            { action.importBulkImportRun(brandUser.brandToken, runToken.id) },
        )
        val routes = if (includeSheetAndImages) sheetAndImageRoutes + submitRoutes else submitRoutes
        assertThat(routes).allSatisfy { route ->
            assertThatThrownBy { route() }.isBadRequest(NOT_A_STAGED_WORKATO_RUN_MESSAGE)
        }
    }

    private fun createRun(): Token<BULK_PRODUCT_IMPORT_RUN> =
        action.createBulkImportRun(brandUser.brandToken, null).runToken!!.toToken()

    private fun putSheet(runToken: Token<BULK_PRODUCT_IMPORT_RUN>, rows: List<Map<ProductColumnIdentifier, Any>>) {
        action.updateBulkImportSheet(brandUser.brandToken, runToken.id, sheetUpload(productSheetBytes(rows)))
    }

    private fun productSheetBytes(rows: List<Map<ProductColumnIdentifier, Any>>): ByteArray =
        testBulkProductSheetCreator.productSheetBytes(brandUser, rows)

    private fun invalidStatusRow(name: String): Map<ProductColumnIdentifier, Any> =
        cleanProductRow + mapOf(STATUS_V2 to INVALID_PRODUCT_STATUS, PRODUCT_NAME to name)

    private fun findRun(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): StoredImportRun =
        transactor.callPrimaryReadOnly { session -> BulkProductImportRunTestQueries.findStoredRun(session, runToken) }

    private fun updateRunStatus(runToken: Token<BULK_PRODUCT_IMPORT_RUN>, status: ImportStatus) {
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbRun.status = status
            session.update(dbRun)
        }
    }

    private fun countBrandProducts(): Int = transactor.callPrimaryReadOnly { session ->
        ProductQueries.findProductTokensByBrandTokenForBrand(session, brandUser.getBrandToken()).size
    }

    private fun sheetUpload(
        bytes: ByteArray,
        contentType: String = ExtraMediaTypes.APPLICATION_SPREADSHEET,
    ): MultipartReader = MultipartBody.Builder()
        .setType(MultipartBody.FORM)
        .addFormDataPart("file", "products.xlsx", bytes.toRequestBody(contentType.toMediaType()))
        .build()
        .toReader()

    private fun imageUpload(
        names: List<String?>,
        bytes: ByteArray = GIFTestUtil.getInputStream().readBytes(),
    ): MultipartReader {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("unrelated", "value")
        for (name in names) {
            body.addFormDataPart("files", name, bytes.toRequestBody("image/jpeg".toMediaType()))
        }
        return body.build().toReader()
    }

    private fun MultipartBody.toReader(): MultipartReader {
        val buffer = Buffer()
        writeTo(buffer)
        return MultipartReader(buffer, boundary)
    }
}
