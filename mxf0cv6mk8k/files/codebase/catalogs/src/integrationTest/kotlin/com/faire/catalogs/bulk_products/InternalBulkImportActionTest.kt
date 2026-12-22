package com.faire.catalogs.bulk_products

import com.faire.brand.product_xlsx.internal_service.CreateBulkImportRunResponse
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunErrorsResponse
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunResponse
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunResponse.Status.IN_PROGRESS
import com.faire.brand.product_xlsx.internal_service.ImportBulkImportRunResponse
import com.faire.brand.product_xlsx.internal_service.UpdateBulkImportSheetResponse
import com.faire.brand.product_xlsx.internal_service.ValidateBulkImportRunResponse
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_WORKATO_BULK_IMPORTS_260827
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.toToken
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.session.ExternalServiceName.WORKATO
import com.faire.images.GIFTestUtil
import com.faire.misk.TestEndpointInvoker
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNSUPPORTED_FORMAT
import com.faire.proto.data.ImageBatchUploadResponse
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import com.faire.users.FakeInternalUserIdentityServiceApi
import com.faire.webserver.ExtraMediaTypes
import com.squareup.wire.ProtoAdapter
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BLANKET = "Blanket"
private const val WORKATO_SECRET = "secret-workato-token"
private const val RUNS_PATH = "/api/catalogs/internal/bulk-imports/brands/%s/runs"
private const val ACCEPT_HEADER = "Accept"
private const val EXTERNAL_SERVICE_HEADER = "X-IF-EXTERNAL-SERVICE"

private val JPEG = "image/jpeg".toMediaType()

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class InternalBulkImportActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var internalUserIdentityServiceApi: FakeInternalUserIdentityServiceApi

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        secretConfigVars.overrideSecret(BackendSecretConfigKey.WORKATO_WEBHOOK_SECRET, WORKATO_SECRET)
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(BLANKET)
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
        settingsMutator.writeSingleValue(ENABLE_WORKATO_BULK_IMPORTS_260827, true, brandUser.brandToken)
    }

    @Test
    fun `workato creates a dry run import run attributed to the robot user`() {
        val runToken = createRun(brandUser)

        val dbRun = findRun(runToken)
        assertThat(dbRun.brandToken).isEqualTo(brandUser.getBrandToken())
        assertThat(dbRun.type).isEqualTo(BULK_UPLOADER)
        assertThat(dbRun.mode).isEqualTo(DRY_RUN)
        assertThat(dbRun.userToken).isEqualTo(internalUserIdentityServiceApi.robotUserToken)
    }

    @Test
    fun `workato replaces the sheet on a staged run`() {
        val runToken = createRun(brandUser)
        val documentIdBefore = findRun(runToken).documentId

        val response = call("PUT", runPath(brandUser, runToken, "/sheet"), sheetBody(brandUser))

        assertThat(response.code).isEqualTo(200)
        assertThat(response.decode(UpdateBulkImportSheetResponse.ADAPTER).runToken).isEqualTo(runToken.id)
        assertThat(findRun(runToken).documentId).isNotEqualTo(documentIdBefore)
    }

    @Test
    fun `workato image batch reports per-file success and failure`() {
        val runToken = createRun(brandUser)
        val body = imagesBody("0.jpeg" to GIFTestUtil.getInputStream().readBytes(), "1.jpeg" to "test".toByteArray())

        val expectedUploadSuccess = mapOf("0.jpeg" to true, "1.jpeg" to false)
        val expectedFailureMessages =
            mapOf("1.jpeg" to "This image format isn’t supported. Save the image as a JPG, PNG, or WebP and upload again.")
        val expectedFailureCodes = mapOf("1.jpeg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNSUPPORTED_FORMAT)

        val responseBytes = call("POST", runPath(brandUser, runToken, "/images"), body).successBytes()

        assertThat(ImageBatchUploadResponse.ADAPTER.decode(responseBytes)).isEqualTo(
            ImageBatchUploadResponse(
                fileNameUploadSuccess = expectedUploadSuccess,
                fileNameFailureMessages = expectedFailureMessages,
                fileNameFailureCodes = expectedFailureCodes,
            ),
        )
        val legacyBytes = ImageBatchUploadResponse(
            fileNameUploadSuccess = expectedUploadSuccess,
            fileNameFailureMessages = expectedFailureMessages,
        ).encode()
        val codeBytes = ImageBatchUploadResponse(fileNameFailureCodes = expectedFailureCodes).encode()
        assertThat(responseBytes).isEqualTo(legacyBytes + codeBytes)
        assertThat(findRun(runToken).uploadedImageCount).isEqualTo(1L)
    }

    @Test
    @RunJobs
    fun `workato validates a staged run as a dry run`() {
        val runToken = createRunWithSheet(brandUser)

        val response = call("POST", runPath(brandUser, runToken, "/validate"))
        testBulkProductSheetCreator.processImportRunOverview()

        assertThat(response.decode(ValidateBulkImportRunResponse.ADAPTER).runToken).isEqualTo(runToken.id)
        assertThat(hasOverview(runToken)).isTrue()
        assertThat(findRun(runToken).mode).isEqualTo(DRY_RUN)
    }

    @Test
    @RunJobs
    fun `workato commits a staged run on import`() {
        val runToken = createRunWithSheet(brandUser)

        val response = call("POST", runPath(brandUser, runToken, "/import"))

        assertThat(response.decode(ImportBulkImportRunResponse.ADAPTER).runToken).isEqualTo(runToken.id)
        assertThat(findRun(runToken).mode).isEqualTo(COMMIT)
    }

    @Test
    fun `workato gets an in progress run without a summary before any pass`() {
        val runToken = createRun(brandUser)

        val response = call("GET", runPath(brandUser, runToken, "")).decode(GetBulkImportRunResponse.ADAPTER)

        assertThat(response.runToken).isEqualTo(runToken.id)
        assertThat(response.status).isEqualTo(IN_PROGRESS)
        assertThat(response.summary).isNull()
    }

    @Test
    @RunJobs
    fun `workato gets an empty error list for a clean dry run`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false, brandUser.brandToken)
        val runToken = createRunWithSheet(brandUser)
        assertThat(callForCode("POST", runPath(brandUser, runToken, "/validate"))).isEqualTo(200)
        testBulkProductSheetCreator.processImportRunOverview()

        val response = call("GET", runPath(brandUser, runToken, "/errors"))

        assertThat(response.decode(GetBulkImportRunErrorsResponse.ADAPTER).errors).isEmpty()
    }

    @Test
    fun `returns not found when the run belongs to another brand`() {
        val otherBrandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
        settingsMutator.writeSingleValue(ENABLE_WORKATO_BULK_IMPORTS_260827, true, otherBrandUser.brandToken)
        val otherBrandRunToken = createRun(otherBrandUser)

        assertThat(runRoutes(brandUser, otherBrandRunToken)).allSatisfy { (method, path, body) ->
            assertThat(callForCode(method, path, body)).describedAs("$method $path").isEqualTo(404)
        }
    }

    @Test
    fun `rejects callers without valid workato credentials`() {
        val runToken = createRun(brandUser)
        val invalidCredentials = listOf(null, "$WORKATO=wrong-secret", "NOT_A_SERVICE=$WORKATO_SECRET")
        val routes = listOf(Triple("POST", RUNS_PATH.format(brandUser.brandToken), null)) + runRoutes(brandUser, runToken)

        assertThat(invalidCredentials).allSatisfy { credentials ->
            assertThat(routes).allSatisfy { (method, path, body) ->
                assertThat(callForCode(method, path, body, credentials))
                    .describedAs("$method $path with $credentials")
                    .isEqualTo(403)
            }
        }
    }

    private fun runRoutes(
        brandUser: BrandUserTester,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): List<Triple<String, String, RequestBody?>> = listOf(
        Triple("PUT", runPath(brandUser, runToken, "/sheet"), sheetBody(brandUser)),
        Triple("POST", runPath(brandUser, runToken, "/images"), imagesBody()),
        Triple("POST", runPath(brandUser, runToken, "/validate"), null),
        Triple("POST", runPath(brandUser, runToken, "/import"), null),
        Triple("GET", runPath(brandUser, runToken, ""), null),
        Triple("GET", runPath(brandUser, runToken, "/errors"), null),
    )

    private fun createRun(brandUser: BrandUserTester): Token<BULK_PRODUCT_IMPORT_RUN> =
        call("POST", RUNS_PATH.format(brandUser.brandToken))
            .decode(CreateBulkImportRunResponse.ADAPTER)
            .runToken!!
            .toToken()

    private fun createRunWithSheet(brandUser: BrandUserTester): Token<BULK_PRODUCT_IMPORT_RUN> {
        val runToken = createRun(brandUser)
        assertThat(callForCode("PUT", runPath(brandUser, runToken, "/sheet"), sheetBody(brandUser))).isEqualTo(200)
        return runToken
    }

    private fun runPath(brandUser: BrandUserTester, runToken: Token<BULK_PRODUCT_IMPORT_RUN>, suffix: String): String =
        "${RUNS_PATH.format(brandUser.brandToken)}/${runToken.id}$suffix"

    private fun sheetBody(brandUser: BrandUserTester): RequestBody {
        val sheet = testBulkProductSheetCreator.productSheetBytes(
            brandUser,
            listOf(
                mapOf(
                    STATUS_V2 to "Draft",
                    PRODUCT_NAME to "Baby Yoda Robe",
                    PRODUCT_TYPE to BLANKET,
                    PRODUCT_DESCRIPTION to "Has furry collar",
                ),
            ),
        )
        return MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", "products.xlsx", sheet.toRequestBody(ExtraMediaTypes.APPLICATION_SPREADSHEET.toMediaType()))
            .build()
    }

    private fun imagesBody(
        vararg images: Pair<String, ByteArray> = arrayOf("0.jpeg" to GIFTestUtil.getInputStream().readBytes()),
    ): RequestBody {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
        for ((name, bytes) in images) {
            body.addFormDataPart("files", name, bytes.toRequestBody(JPEG))
        }
        return body.build()
    }

    private fun call(
        method: String,
        path: String,
        body: RequestBody? = null,
        credentials: String? = "$WORKATO=$WORKATO_SECRET",
    ): Response = endpointInvoker.invoke(
        path = path,
        method = method,
        requestBody = body ?: ByteArray(0).toRequestBody().takeIf { method != "GET" },
        sessionHeaderValue = null,
        headers = httpHeadersOf(
            *listOfNotNull(
                ACCEPT_HEADER to ExtraMediaTypes.APPLICATION_PROTOBUF,
                credentials?.let { EXTERNAL_SERVICE_HEADER to it },
            ).toTypedArray(),
        ),
    )

    private fun callForCode(
        method: String,
        path: String,
        body: RequestBody? = null,
        credentials: String? = "$WORKATO=$WORKATO_SECRET",
    ): Int = call(method, path, body, credentials).use { it.code }

    private fun <T : Any> Response.decode(adapter: ProtoAdapter<T>): T = adapter.decode(successBytes())

    private fun Response.successBytes(): ByteArray = use {
        val bytes = body.bytes()
        assertThat(code).describedAs(String(bytes)).isEqualTo(200)
        bytes
    }

    private fun hasOverview(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): Boolean =
        transactor.callPrimaryReadOnly { session -> BulkProductImportRunTestQueries.hasOverview(session, runToken) }

    private fun findRun(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): StoredImportRun =
        transactor.callPrimaryReadOnly { session -> BulkProductImportRunTestQueries.findStoredRun(session, runToken) }
}
