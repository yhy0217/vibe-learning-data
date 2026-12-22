package com.faire.catalogs.bulk_products

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.external.DbBatchOperation
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.FAIRE_LINESHEET
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

private const val PENDING_RUN_DOCUMENT_ID = "test/pending-doc.xlsx"

private object RealBrandBulkProductServiceCreateImportRunTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBrandBulkProductServiceCreateImportRunTest {

    @MiskTestModule
    private val module = RealBrandBulkProductServiceCreateImportRunTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val peteRecorder = BulkProductUploadPeteRecorderFixture()
    private val brandBulkProductsFileStore: BrandBulkProductsFileStore = mockk(relaxed = true)
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider = mockk {
        every { getDefaultLocaleKey(any()) } returns LocaleKey.ENGLISH
    }

    private val service by lazy {
        RealBrandBulkProductService(
            bulkProductUploadPeteRecorder = peteRecorder.recorder,
            brandBulkProductExportSizeChecker = mockk(relaxed = true),
            sessionDataProvider = mockk(relaxed = true),
            bulkProductsExportGenerator = mockk(relaxed = true),
            bulkProductsValidationOnlyTemplateGenerator = mockk(relaxed = true),
            importRunFactory = dbBulkProductImportRunFactory,
            transactor = transactor,
            batchOperationFactory = dbBatchOperationFactory,
            jobPublisher = mockk(relaxed = true),
            wireAdapter = wireAdapter,
            clock = clock,
            brandBulkProductsFileStore = brandBulkProductsFileStore,
            brandBulkProductImageFileStore = mockk(relaxed = true),
            settings = settings,
            entityLevelBulkProductImportRunLogIteratorFactory = mockk(relaxed = true),
            shopPreferencesFetcher = mockk(relaxed = true),
            brandExportedCatalogFileStore = mockk(relaxed = true),
            brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
            actionScopedManuallySetBrandTokenForBulkUpload = mockk(relaxed = true),
            documentClassifier = mockk(relaxed = true),
            internalUserIdentityClient = mockk(relaxed = true),
            internalDocumentClient = mockk(relaxed = true),
            internalBrandCatalogUpdateRequisitionClient = mockk(relaxed = true),
            bulkProductImportRunSubmitter = mockk(relaxed = true),
            photoUploadsSaver = mockk(relaxed = true),
        )
    }

    @Test
    fun `createImportRun persists explicit dry run mode`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, false)
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()

        val importRun = service.createImportRun(
            brandToken = brandToken,
            userToken = userToken,
            inputStream = ByteArrayInputStream(byteArrayOf()),
            importType = BULK_UPLOADER,
            brandCatalogUpdateRequisitionToken = null,
            mode = DRY_RUN,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findBulkProductImportRunByTokenFor(session, importRun.token!!.toToken(), brandToken)
            assertThat(dbRun.mode).isEqualTo(DRY_RUN)
        }
        assertRunCreated(brandToken, importRun, BULK_UPLOADER, llmXpEnabled = false)
    }

    @Test
    fun `createImportRun persists dry run mode for validation only imports`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()

        val importRun = service.createImportRun(
            brandToken = brandToken,
            userToken = userToken,
            inputStream = ByteArrayInputStream(byteArrayOf()),
            importType = VALIDATION_ONLY,
            brandCatalogUpdateRequisitionToken = null,
            mode = COMMIT,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findBulkProductImportRunByTokenFor(session, importRun.token!!.toToken(), brandToken)
            assertThat(dbRun.mode).isEqualTo(DRY_RUN)
        }
        assertRunCreated(brandToken, importRun, VALIDATION_ONLY, llmXpEnabled = true)
    }

    @Test
    fun `createImportRun without input stream creates run without uploading document`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, false)
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        var saveToS3CallCount = 0
        every { brandBulkProductsFileStore.getDocumentId(any()) } returns PENDING_RUN_DOCUMENT_ID
        every { brandBulkProductsFileStore.saveToS3(any<String>(), any<InputStream>()) } answers {
            saveToS3CallCount++
        }

        val importRun = service.createImportRun(
            brandToken = brandToken,
            userToken = userToken,
            inputStream = null,
            importType = BULK_UPLOADER,
            brandCatalogUpdateRequisitionToken = null,
            mode = DRY_RUN,
        )

        assertThat(saveToS3CallCount).isEqualTo(0)
        transactor.callPrimaryReadOnly { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findBulkProductImportRunByTokenFor(session, importRun.token!!.toToken(), brandToken)
            assertThat(dbRun.brandToken).isEqualTo(brandToken)
            assertThat(dbRun.userToken).isEqualTo(userToken)
            assertThat(dbRun.type).isEqualTo(BULK_UPLOADER)
            assertThat(dbRun.mode).isEqualTo(DRY_RUN)
            assertThat(dbRun.documentId).isEqualTo(PENDING_RUN_DOCUMENT_ID)
        }
        assertRunCreated(brandToken, importRun, BULK_UPLOADER, llmXpEnabled = false)
    }

    @Test
    fun `importProductsFromXlsxAsync records a validation only run`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        val brandToken = brandBuilderProvider.get().build().token

        val importRun = service.importProductsFromXlsxAsync(
            brandToken = brandToken,
            userToken = Token.generate<USER>(),
            inputStream = ByteArrayInputStream(byteArrayOf()),
            importType = VALIDATION_ONLY,
            mode = DRY_RUN,
        )

        assertRunCreated(brandToken, importRun, VALIDATION_ONLY, llmXpEnabled = true)
    }

    private fun assertRunCreated(
        brandToken: Token<BRAND>,
        importRun: BulkProductImportRun,
        importType: ImportType,
        llmXpEnabled: Boolean,
    ) {
        assertThat(peteRecorder.runCreatedParameters()).containsExactly(
            listOf(brandToken.id, importRun.token!!, FAIRE_LINESHEET.name, importType.name, "false", llmXpEnabled.toString()),
        )
    }
}
