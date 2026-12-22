package com.faire.catalogs.bulk_products

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BrandBulkProductExportSizeChecker
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator
import com.faire.catalogs.bulk_products.service.BulkProductsValidationOnlyTemplateGenerator
import com.faire.catalogs.bulk_products.service.BulkUploaderDocumentClassifier
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.EntityLevelBulkProductImportRunLogIterator
import com.faire.catalogs.bulk_products.service.ManuallySetBrandTokenForBulkUpload
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.TestClock
import com.faire.external.DbBatchOperation
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.data.GroupedBulkProductImportRunLog
import com.faire.settings.Settings
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SEED_RUN_DOCUMENT_ID = "test/doc.xlsx"
private const val ERROR_ROW_NUMBER = 4
private const val LOCALIZED_WARNING = "Inventaire mis a jour"
private const val ENGLISH_WARNING = "Inventory updated"
private const val LOG_ROW_KEY = "Cool Blanket"
private const val LOG_ROOT_ENTITY_TOKEN = "root_entity"

private object RealBrandBulkProductServiceSavedRowNotesComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBrandBulkProductServiceSavedRowNotesComponentTest {

    @MiskTestModule
    private val module = RealBrandBulkProductServiceSavedRowNotesComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductImportRunLogFactory: DbBulkProductImportRunLogFactory

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider = mockk(relaxed = true)
    private val validationOnlyTemplate: BulkProductsValidationOnlyTemplateGenerator = mockk(relaxed = true)
    private val entityLogIteratorFactory: EntityLevelBulkProductImportRunLogIterator.Factory = mockk(relaxed = true)
    private val actionScopedBrandToken:
        ActionScopedOptional<ManuallySetBrandTokenForBulkUpload> = mockk(relaxed = true)

    private val service by lazy {
        every { brandCatalogLocaleKeyProvider.getDefaultLocaleKey(any()) } returns LocaleKey.ENGLISH
        every { entityLogIteratorFactory.create(any(), any(), any()) } answers { call ->
            EntityLevelBulkProductImportRunLogIterator(
                transactor = transactor,
                wireCache = mockk(relaxed = true),
                settings = settings,
                brandToken = arg(0),
                bulkProductImportRunToken = arg(1),
                pageSize = arg(2),
            )
        }
        RealBrandBulkProductService(
            bulkProductUploadPeteRecorder = mockk(relaxed = true),
            brandBulkProductExportSizeChecker = mockk<BrandBulkProductExportSizeChecker>(relaxed = true),
            sessionDataProvider = mockk<SessionDataProvider>(relaxed = true),
            bulkProductsExportGenerator = mockk<BulkProductsExportGenerator>(relaxed = true),
            bulkProductsValidationOnlyTemplateGenerator = validationOnlyTemplate,
            importRunFactory = dbBulkProductImportRunFactory,
            transactor = transactor,
            batchOperationFactory = dbBatchOperationFactory,
            jobPublisher = mockk<JobPublisher>(relaxed = true),
            wireAdapter = wireAdapter,
            clock = clock,
            brandBulkProductsFileStore = mockk<BrandBulkProductsFileStore>(relaxed = true),
            brandBulkProductImageFileStore = mockk<BrandBulkProductImageFileStore>(relaxed = true),
            settings = settings,
            entityLevelBulkProductImportRunLogIteratorFactory = entityLogIteratorFactory,
            shopPreferencesFetcher = mockk<ShopPreferencesFetcher>(relaxed = true),
            brandExportedCatalogFileStore = mockk<BrandExportedCatalogFileStore>(relaxed = true),
            brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
            actionScopedManuallySetBrandTokenForBulkUpload = actionScopedBrandToken,
            documentClassifier = mockk<BulkUploaderDocumentClassifier>(relaxed = true),
            internalUserIdentityClient = mockk(relaxed = true),
            internalDocumentClient = mockk(relaxed = true),
            internalBrandCatalogUpdateRequisitionClient = mockk(relaxed = true),
            bulkProductImportRunSubmitter = mockk(relaxed = true),
            photoUploadsSaver = mockk(relaxed = true),
        )
    }

    @Test
    fun `grouped logs attach a saved row's note to its success entry and keep the warning entry`() {
        val (brandToken, runToken) = seedRun()
        seedNoteAndSuccessOnSameRow(runToken)

        val grouped = service.getGroupedBulkProductImportRunLogs(brandToken, runToken)

        assertThat(grouped).containsExactlyInAnyOrder(
            GroupedBulkProductImportRunLog(
                rowNumberStart = ERROR_ROW_NUMBER,
                rowNumberEnd = ERROR_ROW_NUMBER,
                productName = LOG_ROW_KEY,
                productToken = "",
                status = ROW_WARNING,
                statusMessage = LOCALIZED_WARNING,
                englishStatusMessage = ENGLISH_WARNING,
                issues = listOf(noteIssue()),
            ),
            GroupedBulkProductImportRunLog(
                rowNumberStart = ERROR_ROW_NUMBER,
                rowNumberEnd = ERROR_ROW_NUMBER,
                productName = LOG_ROW_KEY,
                productToken = LOG_ROOT_ENTITY_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED,
                issues = listOf(noteIssue()),
            ),
        )
    }

    @Test
    fun `entity logs attach a saved row's note to its success line and keep the warning line`() {
        val (brandToken, runToken) = seedRun()
        seedNoteAndSuccessOnSameRow(runToken)

        val logs = service.getBulkProductImportRunEntityLogs(brandToken, runToken)

        assertThat(logs).containsExactlyInAnyOrder(
            EntityLevelBulkProductImportRunLog(
                runToken = runToken.id,
                rowNumber = ERROR_ROW_NUMBER,
                productName = LOG_ROW_KEY,
                status = ROW_WARNING,
                statusMessage = LOCALIZED_WARNING,
                englishStatusMessage = ENGLISH_WARNING,
                issues = listOf(noteIssue()),
            ),
            EntityLevelBulkProductImportRunLog(
                runToken = runToken.id,
                rowNumber = ERROR_ROW_NUMBER,
                productName = LOG_ROW_KEY,
                productToken = LOG_ROOT_ENTITY_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED,
                issues = listOf(noteIssue()),
            ),
        )
    }

    private fun seedRun(): Pair<Token<BRAND>, Token<BULK_PRODUCT_IMPORT_RUN>> {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        val runToken: Token<BULK_PRODUCT_IMPORT_RUN> = Token.generate()

        transactor.callPrimary { session ->
            val batchOp = dbBatchOperationFactory.create(session, userToken)
            dbBulkProductImportRunFactory.create(
                session = session,
                token = runToken,
                documentId = SEED_RUN_DOCUMENT_ID,
                brandToken = brandToken,
                userToken = userToken,
                type = BULK_UPLOADER,
                batchOperationToken = batchOp.token,
            )
        }

        return brandToken to runToken
    }

    private fun seedNoteAndSuccessOnSameRow(runToken: Token<BULK_PRODUCT_IMPORT_RUN>) {
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbBulkProductImportRunLogFactory.createRowWarningLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                rowNumber = ERROR_ROW_NUMBER,
                rowKey = LOG_ROW_KEY,
                statusMessage = LOCALIZED_WARNING,
                englishStatusMessage = ENGLISH_WARNING,
            )
            dbBulkProductImportRunLogFactory.createRowSuccessLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                rowNumber = ERROR_ROW_NUMBER,
                rowKey = LOG_ROW_KEY,
                rootEntityToken = LOG_ROOT_ENTITY_TOKEN,
                action = ENTITY_CREATED,
            )
        }
    }

    private fun noteIssue(): BulkProductImportIssue {
        return BulkProductImportIssue(message = LOCALIZED_WARNING, englishMessage = ENGLISH_WARNING)
    }
}
