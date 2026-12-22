package com.faire.catalogs.bulk_products

import com.faire.api.isBadRequest
import com.faire.api.isTooManyRequests
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.catalog.client.FakeInternalBrandCatalogUpdateRequisitionServiceApi
import com.faire.brand.catalog.client.InternalBrandCatalogUpdateRequisitionClient
import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLED_LINESHEET_INGESTION_USER_TEMPLATES
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverview
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.mapper.jobs.LinesheetMapperExecutionJobHandler
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BrandBulkProductExportSizeChecker
import com.faire.catalogs.bulk_products.service.BrandBulkProductService.ProductExportResponse.Asynchronous
import com.faire.catalogs.bulk_products.service.BrandBulkProductService.ProductExportResponse.Synchronous
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver.annotatedFileItemToken
import com.faire.catalogs.bulk_products.service.BulkProductImportRunSubmitter
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator
import com.faire.catalogs.bulk_products.service.BulkProductsValidationOnlyTemplateGenerator
import com.faire.catalogs.bulk_products.service.BulkUploaderDocumentClassifier
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.DefaultProductExport
import com.faire.catalogs.bulk_products.service.EntityLevelBulkProductImportRunLogIterator
import com.faire.catalogs.bulk_products.service.ManuallySetBrandTokenForBulkUpload
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.catalogs.bulk_products.service.toIssues
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.TokenType.USER
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.TestClock
import com.faire.documents.FakeInternalDocumentServiceApi
import com.faire.documents.InternalDocumentClient
import com.faire.external.BatchOperationQueries
import com.faire.external.DbBatchOperation
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.brand.catalog.BrandCatalogUpdateRequisition.Type.LINE_SHEET_INGESTION
import com.faire.proto.data.BatchedProductImportRunRequest.ClassificationToDocumentTokens
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.ETSY_LINESHEET
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_LINESHEET
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.FAIRE_LINESHEET
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.SHOPIFY_LINESHEET
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.WOO_COMMERCE_LINESHEET
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_FILE
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.proto.data.BulkProductImportRunOverview
import com.faire.proto.data.BulkUploadDocumentClassification.ETSY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.SHOPIFY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.WOO_COMMERCE_TEMPLATE
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.data.GroupedBulkProductImportRunLog
import com.faire.proto.data.RunLevelBulkProductImportRunLog
import com.faire.proto.data.ShopPreferences
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.users.FakeInternalMilestoneServiceApi
import com.faire.xlsx.columns.filters.ExportColumnFilters
import com.faire.xlsx.sheets.WritableSheet
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit

private const val PRODUCT_NAME_TOO_LONG_ERROR = "Value for Product Name (English) exceeds max length of 60"
private const val DRAFT_CREATED_COUNT = 7L
private const val ERROR_ROW_NUMBER = 4
private const val SEED_RUN_DOCUMENT_ID = "test/doc.xlsx"
private const val REPLACEMENT_DOCUMENT_ID = "test/doc-replacement.xlsx"
private const val IMPORT_RUN_ALREADY_IMPORTED_MESSAGE = "Import run has already been imported"
private const val CANNOT_MODIFY_IMPORTED_RUN_MESSAGE = "Cannot modify an import run which has already been imported"
private const val REVALIDATION_UPLOADED_IMAGE_COUNT = 2L
private const val PLACEHOLDER_ERROR = "error"
private const val EXPORT_DOCUMENT_FILE_NAME = "test.xlsx"
private const val FAIRE_TEMPLATE_DOCUMENT_COUNT = 3
private const val LOCALIZED_CELL_ERROR = "Valeur pour Nom du produit trop longue"
private const val ENGLISH_CELL_ERROR = "Value for Product Name exceeds max length"
private const val ERROR_COLUMN_IDENTIFIER = "product_name"
private const val LOCALIZED_WARNING = "Inventaire mis a jour"
private const val LOCALIZED_FILE_ERROR = "Fichier invalide"
private const val ENGLISH_FILE_ERROR = "Invalid file"
private const val LOG_ROW_KEY = "Cool Blanket"
private const val LOG_ROOT_ENTITY_TOKEN = "root_entity"
private const val LOCALIZED_TRUNCATION_NOTE = "Nous avons arrete a la ligne 9"
private const val ENGLISH_TRUNCATION_NOTE = "We stopped processing the file at line 9"
private const val TRUNCATION_ROW_NUMBER = 9
private val MAPPED_USER_TEMPLATES = setOf(
    SHOPIFY_TEMPLATE,
    ETSY_TEMPLATE,
    WOO_COMMERCE_TEMPLATE,
    FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE,
)

private object RealBrandBulkProductServiceComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBrandBulkProductServiceComponentTest {

    @MiskTestModule
    private val module = RealBrandBulkProductServiceComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductExportChunkFactory: DbCatalogsBulkProductExportChunk.Factory

    @Inject
    private lateinit var dbBulkProductImportRunOverviewFactory: DbCatalogsBulkProductImportRunOverview.Factory

    @Inject
    private lateinit var dbBulkProductImportRunLogFactory: DbBulkProductImportRunLogFactory

    @Inject
    private lateinit var internalDocumentServiceApi: FakeInternalDocumentServiceApi

    @Inject
    private lateinit var internalDocumentClient: InternalDocumentClient

    @Inject
    private lateinit var internalMilestoneServiceApi: FakeInternalMilestoneServiceApi

    @Inject
    private lateinit var internalBrandCatalogUpdateRequisitionServiceApi: FakeInternalBrandCatalogUpdateRequisitionServiceApi

    @Inject
    private lateinit var internalBrandCatalogUpdateRequisitionClient: InternalBrandCatalogUpdateRequisitionClient

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val brandBulkProductsFileStore: BrandBulkProductsFileStore = mockk(relaxed = true)
    private val brandBulkProductImageFileStore: BrandBulkProductImageFileStore = mockk(relaxed = true)
    private val brandExportedCatalogFileStore: BrandExportedCatalogFileStore = mockk(relaxed = true)
    private val shopPreferencesFetcher: ShopPreferencesFetcher = mockk(relaxed = true)
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider = mockk(relaxed = true)
    private val documentClassifier: BulkUploaderDocumentClassifier = mockk(relaxed = true)
    private val bulkProductsExportGenerator: BulkProductsExportGenerator = mockk(relaxed = true)
    private val validationOnlyTemplate: BulkProductsValidationOnlyTemplateGenerator = mockk(relaxed = true)
    private val exportSizeChecker: BrandBulkProductExportSizeChecker = mockk(relaxed = true)
    private val sessionDataProvider: SessionDataProvider = mockk(relaxed = true)
    private val entityLogIteratorFactory: EntityLevelBulkProductImportRunLogIterator.Factory = mockk(relaxed = true)
    private val actionScopedBrandToken:
        ActionScopedOptional<ManuallySetBrandTokenForBulkUpload> = mockk(relaxed = true)
    private val jobPublisher: JobPublisher = mockk(relaxed = true)

    private val service by lazy {
        every { brandCatalogLocaleKeyProvider.getDefaultLocaleKey(any()) } returns LocaleKey.ENGLISH
        every { brandBulkProductsFileStore.checkExistsInS3(any()) } returns true
        // Wire iterator factory to return a real iterator each time it's invoked.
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
            brandBulkProductExportSizeChecker = exportSizeChecker,
            sessionDataProvider = sessionDataProvider,
            bulkProductsExportGenerator = bulkProductsExportGenerator,
            bulkProductsValidationOnlyTemplateGenerator = validationOnlyTemplate,
            importRunFactory = dbBulkProductImportRunFactory,
            transactor = transactor,
            batchOperationFactory = dbBatchOperationFactory,
            jobPublisher = jobPublisher,
            wireAdapter = wireAdapter,
            clock = clock,
            brandBulkProductsFileStore = brandBulkProductsFileStore,
            brandBulkProductImageFileStore = brandBulkProductImageFileStore,
            settings = settings,
            entityLevelBulkProductImportRunLogIteratorFactory = entityLogIteratorFactory,
            shopPreferencesFetcher = shopPreferencesFetcher,
            brandExportedCatalogFileStore = brandExportedCatalogFileStore,
            brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
            actionScopedManuallySetBrandTokenForBulkUpload = actionScopedBrandToken,
            documentClassifier = documentClassifier,
            internalUserIdentityClient = mockk(relaxed = true),
            internalDocumentClient = internalDocumentClient,
            internalBrandCatalogUpdateRequisitionClient = internalBrandCatalogUpdateRequisitionClient,
            bulkProductImportRunSubmitter = BulkProductImportRunSubmitter(
                transactor = transactor,
                batchOperationFactory = dbBatchOperationFactory,
                jobPublisher = jobPublisher,
                sessionDataProvider = sessionDataProvider,
                brandBulkProductsFileStore = brandBulkProductsFileStore,
                brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
                internalMilestoneServiceApi = internalMilestoneServiceApi,
                productCreationSourceTracker = mockk(relaxed = true),
            ),
            photoUploadsSaver = mockk(relaxed = true),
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

    @Test
    fun `getBulkProductImportRunDetails returns persisted overview when present`() {
        val (brandToken, runToken) = seedRun()

        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbBulkProductImportRunOverviewFactory.create(
                session = session,
                bulkProductImportRun = dbRun,
                productsCreatedCount = 0L,
                productsDraftCreatedCount = DRAFT_CREATED_COUNT,
                productsUpdatedCount = 0L,
                productsUnchangedCount = 0L,
                productsWithErrorsCount = 0L,
                productsDeletedCount = 0L,
                productsWithWarningsCount = 0L,
                productsWithQualityIssuesCount = 0L,
                fileIsInvalid = false,
            )
        }

        val details = service.getBulkProductImportRunDetails(brandToken, runToken)

        assertThat(details.runOverview!!.productsDraftCreatedCount).isEqualTo(DRAFT_CREATED_COUNT)
    }

    @Test
    fun `getBulkProductImportRunEntityLogs returns persisted entity logs`() {
        val (brandToken, runToken) = seedRun()

        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbBulkProductImportRunLogFactory.createRowErrorLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                rowNumber = ERROR_ROW_NUMBER,
                error = BulkImportError(
                    localizedMessage = PRODUCT_NAME_TOO_LONG_ERROR,
                    englishMessage = PRODUCT_NAME_TOO_LONG_ERROR,
                ),
            )
        }

        val logs = service.getBulkProductImportRunEntityLogs(brandToken, runToken)

        assertThat(logs).hasSize(1)
        assertThat(logs.single().statusMessage)
            .isEqualTo(PRODUCT_NAME_TOO_LONG_ERROR)
    }

    @Test
    fun `getGroupedBulkProductImportRunLogs returns grouped logs from persisted entity logs`() {
        val (brandToken, runToken) = seedRun()

        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbBulkProductImportRunLogFactory.createRowErrorLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                rowNumber = ERROR_ROW_NUMBER,
                error = BulkImportError(
                    localizedMessage = PRODUCT_NAME_TOO_LONG_ERROR,
                    englishMessage = PRODUCT_NAME_TOO_LONG_ERROR,
                ),
            )
        }

        val grouped = service.getGroupedBulkProductImportRunLogs(brandToken, runToken)

        // The grouper should produce at least one entry covering the persisted error log.
        assertThat(grouped).isNotEmpty()
    }

    @Test
    fun `entity logs expose one issue per error or warning line and none for success lines`() {
        val (brandToken, runToken) = seedRun()
        seedErrorWarningAndSuccessLogs(runToken)

        val logs = service.getBulkProductImportRunEntityLogs(brandToken, runToken)

        assertThat(logs).containsExactly(
            EntityLevelBulkProductImportRunLog(
                runToken = runToken.id,
                rowNumber = ERROR_ROW_NUMBER,
                productName = LOG_ROW_KEY,
                status = ERROR_INVALID_ROW,
                statusMessage = LOCALIZED_CELL_ERROR,
                englishStatusMessage = ENGLISH_CELL_ERROR,
                issues = listOf(
                    BulkProductImportIssue(
                        message = LOCALIZED_CELL_ERROR,
                        englishMessage = ENGLISH_CELL_ERROR,
                        columnIdentifier = ERROR_COLUMN_IDENTIFIER,
                    ),
                ),
            ),
            EntityLevelBulkProductImportRunLog(
                runToken = runToken.id,
                rowNumber = ERROR_ROW_NUMBER + 1,
                productName = LOG_ROW_KEY,
                status = ROW_WARNING,
                statusMessage = LOCALIZED_WARNING,
                issues = listOf(BulkProductImportIssue(message = LOCALIZED_WARNING)),
            ),
            EntityLevelBulkProductImportRunLog(
                runToken = runToken.id,
                rowNumber = ERROR_ROW_NUMBER + 2,
                productName = LOG_ROW_KEY,
                productToken = LOG_ROOT_ENTITY_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED,
                issues = listOf(),
            ),
        )
    }

    @Test
    fun `entity logs keep every pre-existing field unchanged`() {
        val (brandToken, runToken) = seedRun()
        seedErrorWarningAndSuccessLogs(runToken)

        val logsWithoutIssues = service.getBulkProductImportRunEntityLogs(brandToken, runToken)
            .map { it.copy(issues = listOf()) }

        assertThat(logsWithoutIssues).containsExactly(
            EntityLevelBulkProductImportRunLog(
                runToken = runToken.id,
                rowNumber = ERROR_ROW_NUMBER,
                productName = LOG_ROW_KEY,
                status = ERROR_INVALID_ROW,
                statusMessage = LOCALIZED_CELL_ERROR,
                englishStatusMessage = ENGLISH_CELL_ERROR,
            ),
            EntityLevelBulkProductImportRunLog(
                runToken = runToken.id,
                rowNumber = ERROR_ROW_NUMBER + 1,
                productName = LOG_ROW_KEY,
                status = ROW_WARNING,
                statusMessage = LOCALIZED_WARNING,
            ),
            EntityLevelBulkProductImportRunLog(
                runToken = runToken.id,
                rowNumber = ERROR_ROW_NUMBER + 2,
                productName = LOG_ROW_KEY,
                productToken = LOG_ROOT_ENTITY_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED,
            ),
        )
    }

    @Test
    fun `grouped logs carry the issues of the lines they group`() {
        val (brandToken, runToken) = seedRun()
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            listOf(ERROR_ROW_NUMBER, ERROR_ROW_NUMBER + 1).forEach { rowNumber ->
                dbBulkProductImportRunLogFactory.createRowErrorLog(
                    session = session,
                    bulkProductImportRunToken = dbRun.token,
                    rowNumber = rowNumber,
                    rowKey = LOG_ROW_KEY,
                    error = BulkImportError(
                        localizedMessage = LOCALIZED_CELL_ERROR,
                        englishMessage = ENGLISH_CELL_ERROR,
                    ),
                    errorColumnIdentifier = ERROR_COLUMN_IDENTIFIER,
                )
            }
        }

        val grouped = service.getGroupedBulkProductImportRunLogs(brandToken, runToken)

        assertThat(grouped).containsExactly(
            GroupedBulkProductImportRunLog(
                rowNumberStart = ERROR_ROW_NUMBER,
                rowNumberEnd = ERROR_ROW_NUMBER + 1,
                productName = LOG_ROW_KEY,
                productToken = "",
                status = ERROR_INVALID_ROW,
                statusMessage = LOCALIZED_CELL_ERROR,
                englishStatusMessage = ENGLISH_CELL_ERROR,
                issues = listOf(
                    BulkProductImportIssue(
                        message = LOCALIZED_CELL_ERROR,
                        englishMessage = ENGLISH_CELL_ERROR,
                        columnIdentifier = ERROR_COLUMN_IDENTIFIER,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `run details expose one issue per file error and keep the existing run log fields`() {
        val (brandToken, runToken) = seedRun()
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbBulkProductImportRunLogFactory.createFileErrorLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                error = BulkImportError(
                    localizedMessage = LOCALIZED_FILE_ERROR,
                    englishMessage = ENGLISH_FILE_ERROR,
                ),
            )
        }

        val runLog = service.getBulkProductImportRunDetails(brandToken, runToken).runLogs.single()

        assertThat(runLog).isEqualTo(
            RunLevelBulkProductImportRunLog(
                runToken = runToken.id,
                status = ERROR_INVALID_FILE,
                statusMessage = LOCALIZED_FILE_ERROR,
                englishStatusMessage = ENGLISH_FILE_ERROR,
                issues = listOf(
                    BulkProductImportIssue(
                        message = LOCALIZED_FILE_ERROR,
                        englishMessage = ENGLISH_FILE_ERROR,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `file-level note is reported after the file error at run level when core improvements are on`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val (brandToken, runToken) = seedRun()
        seedTruncationNoteAndFileError(runToken)
        seedErrorWarningAndSuccessLogs(runToken)

        val details = service.getBulkProductImportRunDetails(brandToken, runToken)

        assertThat(details.runLogs).containsExactly(
            RunLevelBulkProductImportRunLog(
                runToken = runToken.id,
                status = ERROR_INVALID_FILE,
                statusMessage = LOCALIZED_FILE_ERROR,
                englishStatusMessage = ENGLISH_FILE_ERROR,
                issues = listOf(
                    BulkProductImportIssue(message = LOCALIZED_FILE_ERROR, englishMessage = ENGLISH_FILE_ERROR),
                ),
            ),
            RunLevelBulkProductImportRunLog(
                runToken = runToken.id,
                status = ROW_WARNING,
                statusMessage = LOCALIZED_TRUNCATION_NOTE,
                englishStatusMessage = ENGLISH_TRUNCATION_NOTE,
                issues = listOf(
                    BulkProductImportIssue(
                        message = LOCALIZED_TRUNCATION_NOTE,
                        englishMessage = ENGLISH_TRUNCATION_NOTE,
                    ),
                ),
            ),
        )
        assertThat(details.runOverview!!.productsWithWarningsCount).isEqualTo(1L)
        assertThat(entityLogRowNumbers(brandToken, runToken))
            .containsExactly(ERROR_ROW_NUMBER, ERROR_ROW_NUMBER + 1, ERROR_ROW_NUMBER + 2)
        assertThat(groupedLogRowNumbers(brandToken, runToken)).doesNotContain(TRUNCATION_ROW_NUMBER)
    }

    @Test
    fun `file-level note stays an entity-level warning when core improvements are off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val (brandToken, runToken) = seedRun()
        seedTruncationNoteAndFileError(runToken)
        seedErrorWarningAndSuccessLogs(runToken)

        val details = service.getBulkProductImportRunDetails(brandToken, runToken)

        assertThat(details.runLogs.map { it.status }).containsExactly(ERROR_INVALID_FILE)
        assertThat(details.runOverview!!.productsWithWarningsCount).isEqualTo(2L)
        assertThat(entityLogRowNumbers(brandToken, runToken))
            .containsExactly(ERROR_ROW_NUMBER, ERROR_ROW_NUMBER + 1, ERROR_ROW_NUMBER + 2, TRUNCATION_ROW_NUMBER)
        assertThat(groupedLogRowNumbers(brandToken, runToken)).contains(TRUNCATION_ROW_NUMBER)
    }

    @Test
    fun `toIssues exposes the stored message and column as an issue`() {
        val (_, runToken) = seedRun()
        val issues = transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbBulkProductImportRunLogFactory.createRowErrorLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                rowNumber = ERROR_ROW_NUMBER,
                rowKey = LOG_ROW_KEY,
                error = BulkImportError(
                    localizedMessage = LOCALIZED_CELL_ERROR,
                    englishMessage = ENGLISH_CELL_ERROR,
                ),
                errorColumnIdentifier = ERROR_COLUMN_IDENTIFIER,
            ).toIssues()
        }

        assertThat(issues).containsExactly(
            BulkProductImportIssue(
                message = LOCALIZED_CELL_ERROR,
                englishMessage = ENGLISH_CELL_ERROR,
                columnIdentifier = ERROR_COLUMN_IDENTIFIER,
            ),
        )
    }

    @Test
    fun `createImportRunsFromDocuments with 3 Faire-template docs creates 3 import runs in DB`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()

        val documentTokens = (1..FAIRE_TEMPLATE_DOCUMENT_COUNT).map { i ->
            internalDocumentServiceApi.addDocument("doc-$i.xlsx")
        }

        val result = service.createImportRunsFromDocuments(
            brandToken = brandToken,
            userToken = userToken,
            documentTokens = documentTokens,
            importType = BULK_UPLOADER,
            classificationToDocumentTokens = listOf(),
            brandCatalogUpdateRequisitionToken = null,
        )

        assertThat(result).hasSize(FAIRE_TEMPLATE_DOCUMENT_COUNT)
        assertThat(result.mapNotNull { it.run }.map { it.type }).allMatch { it == BULK_UPLOADER }

        // Each DocumentImportRun result references a unique import-run token, confirming 3 rows were
        // persisted (the factory writes to DB inside transactor.callPrimary on every iteration).
        assertThat(result.mapNotNullToSet { it.run?.token }).hasSize(FAIRE_TEMPLATE_DOCUMENT_COUNT)
    }

    @Test
    fun `getBulkProductImportRunDetails falls back to computed counts when no persisted overview`() {
        val (brandToken, runToken) = seedRun()

        // Create one error log entry that the computed-on-the-fly count would pick up.
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbBulkProductImportRunLogFactory.createRowErrorLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                rowNumber = ERROR_ROW_NUMBER,
                error = BulkImportError(
                    localizedMessage = PLACEHOLDER_ERROR,
                    englishMessage = PLACEHOLDER_ERROR,
                ),
            )
        }

        val details = service.getBulkProductImportRunDetails(brandToken, runToken)

        // No persisted overview was created, so the response should still contain a computed overview
        // (the computeImportRunOverviewCounts path on the service falls back when persisted is null).
        assertThat(details.runOverview).isNotNull()
    }

    @Test
    fun `createImportRunsFromDocuments copies documents to the destination bucket via file store`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()

        val sourceName = EXPORT_DOCUMENT_FILE_NAME
        val documentToken = internalDocumentServiceApi.addDocument(sourceName)

        val movedPairs = mutableListOf<Pair<String, String>>()
        every {
            brandBulkProductsFileStore.moveFileToBucket(any(), any())
        } answers { call ->
            movedPairs.add((call.invocation.args[0] as String) to (call.invocation.args[1] as String))
        }

        service.createImportRunsFromDocuments(
            brandToken = brandToken,
            userToken = userToken,
            documentTokens = listOf(documentToken),
            importType = BULK_UPLOADER,
            classificationToDocumentTokens = listOf(),
            brandCatalogUpdateRequisitionToken = null,
        )

        assertThat(movedPairs).hasSize(1)
        val (source, destination) = movedPairs.single()
        assertThat(source).isEqualTo(sourceName)
        assertThat(destination).isNotEqualTo(sourceName)
    }

    @Test
    fun `exportProducts strips taxonomyTypes from column filters before passing to generator`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        every { exportSizeChecker.isExportTooLarge(any()) } returns false
        every { shopPreferencesFetcher.get(any<Token<BRAND>>()) } returns
            ShopPreferences(useCustomProductSort = false)
        every { actionScopedBrandToken.getOrThrow() } returns ManuallySetBrandTokenForBulkUpload()

        val capturedFilters = mutableListOf<ExportColumnFilters>()
        every {
            bulkProductsExportGenerator.generate(any(), any(), any(), any(), any())
        } answers { call ->
            capturedFilters.add(call.invocation.args[3] as ExportColumnFilters)
            listOf<WritableSheet>()
        }

        val taxonomyToken: Token<TAXONOMY_TYPE> = Token.generate()
        service.exportProducts(
            brandToken = brandToken,
            userToken = userToken,
            productExport = DefaultProductExport,
            columnFilters = ExportColumnFilters(
                taxonomyTypes = setOf(taxonomyToken),
                brandToken = brandToken,
            ),
        )

        assertThat(capturedFilters).hasSize(1)
        // The service must strip the taxonomyTypes before delegating to the generator so the
        // PRODUCT_TYPE picklist on the DataOptions sheet is not narrowed down.
        assertThat(capturedFilters.single().taxonomyTypes).isNull()
    }

    @Test
    fun `exportProducts passes through an empty taxonomyTypes set as null to the generator`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        every { exportSizeChecker.isExportTooLarge(any()) } returns false
        every { shopPreferencesFetcher.get(any<Token<BRAND>>()) } returns
            ShopPreferences(useCustomProductSort = false)
        every { actionScopedBrandToken.getOrThrow() } returns ManuallySetBrandTokenForBulkUpload()

        val capturedFilters = mutableListOf<ExportColumnFilters>()
        every {
            bulkProductsExportGenerator.generate(any(), any(), any(), any(), any())
        } answers { call ->
            capturedFilters.add(call.invocation.args[3] as ExportColumnFilters)
            listOf<WritableSheet>()
        }

        service.exportProducts(
            brandToken = brandToken,
            userToken = userToken,
            productExport = DefaultProductExport,
            columnFilters = ExportColumnFilters(
                taxonomyTypes = setOf(),
                brandToken = brandToken,
            ),
        )

        assertThat(capturedFilters).hasSize(1)
        assertThat(capturedFilters.single().taxonomyTypes).isNull()
    }

    @Test
    fun `createImportRunsFromDocuments excludes classified documents and publishes a mapper job`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, false)
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()

        val faireDocumentToken = internalDocumentServiceApi.addDocument("faire-template.xlsx")
        val etsyDocumentToken = internalDocumentServiceApi.addDocument("etsy-template.xlsx")

        val publishedJobs = mutableListOf<LinesheetMapperExecutionJobHandler.Job>()
        every {
            jobPublisher.publish(any<LinesheetMapperExecutionJobHandler.Job>())
        } answers { call ->
            publishedJobs.add(call.invocation.args[0] as LinesheetMapperExecutionJobHandler.Job)
        }

        val result = service.createImportRunsFromDocuments(
            brandToken = brandToken,
            userToken = userToken,
            documentTokens = listOf(faireDocumentToken, etsyDocumentToken),
            importType = BULK_UPLOADER,
            classificationToDocumentTokens = listOf(
                ClassificationToDocumentTokens(
                    classification = ETSY_TEMPLATE,
                    documentTokens = listOf(etsyDocumentToken.id),
                ),
            ),
            brandCatalogUpdateRequisitionToken = null,
        )

        // Etsy-classified documents are handed off to the async linesheet mapper job and are not
        // part of the "Faire-like" runs returned directly to the caller.
        val faireRun = result.single()
        assertThat(faireRun.documentToken).isEqualTo(faireDocumentToken.id)
        assertThat(faireRun.run?.linesheetType).isEqualTo(FAIRE_LINESHEET)
        assertThat(faireRun.run?.type).isEqualTo(BULK_UPLOADER)

        val etsyJob = publishedJobs.single()
        assertThat(etsyJob.brandToken).isEqualTo(brandToken)
        assertThat(etsyJob.userToken).isEqualTo(userToken)
        assertThat(etsyJob.documentToken).isEqualTo(etsyDocumentToken)
        assertThat(etsyJob.classificationType).isEqualTo(ETSY_LINESHEET)

        // The job's importRunToken (used by LinesheetMapperExecutionJobHandler to transition,
        // submit, and fail the import run) must reference the run actually created for the
        // classified document, not merely some run with a matching document/classification.
        val etsyRun = transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findByToken(session, etsyJob.importRunToken)
        }
        assertThat(etsyRun.documentToken).isEqualTo(etsyDocumentToken)
        assertThat(etsyRun.documentId).isEqualTo(etsyJob.documentId)
        assertThat(etsyRun.brandToken).isEqualTo(brandToken)
        assertThat(etsyRun.type).isEqualTo(BULK_UPLOADER)
        assertThat(etsyRun.linesheetType).isEqualTo(ETSY_LINESHEET)
    }

    @Test
    fun `createImportRunsFromDocuments returns only Faire-like runs when the LLM bulk upload experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        settingsMutator.writeSingleValue(ENABLED_LINESHEET_INGESTION_USER_TEMPLATES, MAPPED_USER_TEMPLATES)
        val faireDocumentToken = internalDocumentServiceApi.addDocument("faire-template.xlsx")
        val mappedDocuments = MAPPED_USER_TEMPLATES.associateWith { template ->
            internalDocumentServiceApi.addDocument("${template.name}.xlsx")
        }
        val publishedJobs = mutableListOf<LinesheetMapperExecutionJobHandler.Job>()
        every { jobPublisher.publish(any<LinesheetMapperExecutionJobHandler.Job>()) } answers { call ->
            publishedJobs.add(call.invocation.args[0] as LinesheetMapperExecutionJobHandler.Job)
        }

        val result = service.createImportRunsFromDocuments(
            brandToken = brandBuilderProvider.get().build().token,
            userToken = Token.generate<USER>(),
            documentTokens = listOf(faireDocumentToken) + mappedDocuments.values,
            importType = BULK_UPLOADER,
            classificationToDocumentTokens = mappedDocuments.map { (classification, document) ->
                ClassificationToDocumentTokens(classification = classification, documentTokens = listOf(document.id))
            },
            brandCatalogUpdateRequisitionToken = null,
        )

        assertThat(result.map { it.run?.linesheetType })
            .containsExactlyInAnyOrder(FAIRE_LINESHEET, FAIRE_LEGACY_MULTI_IMAGE_COLUMN_LINESHEET)
        assertThat(publishedJobs.map { it.classificationType }).containsExactlyInAnyOrder(
            SHOPIFY_LINESHEET,
            ETSY_LINESHEET,
            WOO_COMMERCE_LINESHEET,
            FAIRE_LEGACY_MULTI_IMAGE_COLUMN_LINESHEET,
        )
    }

    @Test
    fun `createImportRun rejects a catalog update requisition that belongs to another brand`() {
        val brandToken = brandBuilderProvider.get().build().token
        val requisitionToken = Token.generate<BRAND_CATALOG_UPDATE_REQUISITION>()
        internalBrandCatalogUpdateRequisitionServiceApi.addRequisition(
            requisitionToken = requisitionToken,
            brandToken = brandBuilderProvider.get().build().token,
            type = LINE_SHEET_INGESTION,
        )

        assertThatThrownBy {
            service.createImportRun(
                brandToken = brandToken,
                userToken = Token.generate<USER>(),
                inputStream = null,
                importType = BULK_UPLOADER,
                brandCatalogUpdateRequisitionToken = requisitionToken,
                mode = COMMIT,
            )
        }.isBadRequest("Brand catalog update requisition does not belong to brand")
    }

    @Test
    fun `createImportRunsFromDocuments associates the brandCatalogUpdateRequisitionToken with each created run`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        val requisitionToken = Token.generate<BRAND_CATALOG_UPDATE_REQUISITION>()
        internalBrandCatalogUpdateRequisitionServiceApi.addRequisition(
            requisitionToken = requisitionToken,
            brandToken = brandToken,
            type = LINE_SHEET_INGESTION,
        )

        val documentTokens = (1..2).map { i -> internalDocumentServiceApi.addDocument("doc-$i.xlsx") }

        val result = service.createImportRunsFromDocuments(
            brandToken = brandToken,
            userToken = userToken,
            documentTokens = documentTokens,
            importType = BULK_UPLOADER,
            classificationToDocumentTokens = listOf(),
            brandCatalogUpdateRequisitionToken = requisitionToken,
        )

        assertThat(result).hasSize(2)
        val persistedRequisitionTokens = transactor.callPrimaryReadOnly { session ->
            result.map { documentImportRun ->
                val runToken = documentImportRun.run!!.token!!.toToken<BULK_PRODUCT_IMPORT_RUN>()
                CatalogsBulkProductImportRunQueries.findByToken(session, runToken).brandCatalogUpdateRequisitionToken
            }
        }
        assertThat(persistedRequisitionTokens).allMatch { it == requisitionToken }
    }

    private fun seedInProgressAsyncExportChunk(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        itemToken: String = "chunk-0",
    ): Token<BATCH_OPERATION> {
        return transactor.callPrimary { session ->
            val dbBatchOperation = dbBatchOperationFactory.create(session, userToken, itemTokens = setOf(itemToken))
            dbBulkProductExportChunkFactory.create(
                session = session,
                batchOperationToken = dbBatchOperation.token,
                batchOperationItemToken = itemToken,
                brandToken = brandToken,
                userToken = userToken,
                startingKey = "a",
                endingKey = "z",
                chunkNumber = 0,
                documentId = "test-document-id",
            )
            dbBatchOperation.token
        }
    }

    private fun completeAsyncExportChunk(batchOperationToken: Token<BATCH_OPERATION>) {
        transactor.callPrimary { session ->
            val dbBatchOperation = BatchOperationQueries.findByToken(session, batchOperationToken)
            val dbBatchOperationItem = dbBatchOperation.items.single()
            dbBatchOperationItem.complete(clock, "https://example.org/download".toHttpUrl())
            session.update(dbBatchOperationItem)
        }
    }

    private fun stubForAsyncExportDispatch() {
        every { exportSizeChecker.isExportTooLarge(any()) } returns true
        every { actionScopedBrandToken.getOrThrow() } returns ManuallySetBrandTokenForBulkUpload()
    }

    @Test
    fun `exportProducts throws tooManyRequests when an async export chunk is already in progress for the same brand and user`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        seedInProgressAsyncExportChunk(brandToken, userToken)
        stubForAsyncExportDispatch()

        assertThatThrownBy {
            service.exportProducts(
                brandToken = brandToken,
                userToken = userToken,
                productExport = DefaultProductExport,
                columnFilters = ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
            )
        }.isTooManyRequests("Another catalog export is in progress")
    }

    @Test
    fun `exportProducts is not blocked by an annotated file export in progress for the same brand and user`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        seedInProgressAsyncExportChunk(brandToken, userToken, itemToken = annotatedFileItemToken(Token.generate()))
        stubForAsyncExportDispatch()

        val response = service.exportProducts(
            brandToken = brandToken,
            userToken = userToken,
            productExport = DefaultProductExport,
            columnFilters = ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
        )

        assertThat(response).isInstanceOf(Asynchronous::class.java)
    }

    @Test
    fun `exportProducts allows a new async export once the in-progress chunk's item has completed`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        val batchOperationToken = seedInProgressAsyncExportChunk(brandToken, userToken)
        completeAsyncExportChunk(batchOperationToken)
        stubForAsyncExportDispatch()

        val response = service.exportProducts(
            brandToken = brandToken,
            userToken = userToken,
            productExport = DefaultProductExport,
            columnFilters = ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
        )

        assertThat(response).isInstanceOf(Asynchronous::class.java)
    }

    @Test
    fun `exportProducts still blocks a new async export before the rate limit window elapses`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        seedInProgressAsyncExportChunk(brandToken, userToken)
        stubForAsyncExportDispatch()
        clock.advance(settings.get(LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES) - 1L, TimeUnit.MINUTES)

        assertThatThrownBy {
            service.exportProducts(
                brandToken = brandToken,
                userToken = userToken,
                productExport = DefaultProductExport,
                columnFilters = ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
            )
        }.isTooManyRequests("Another catalog export is in progress")
    }

    @Test
    fun `exportProducts allows a new async export once the rate limit window has elapsed`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        seedInProgressAsyncExportChunk(brandToken, userToken)
        stubForAsyncExportDispatch()
        clock.advance(settings.get(LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES) + 1L, TimeUnit.MINUTES)

        val response = service.exportProducts(
            brandToken = brandToken,
            userToken = userToken,
            productExport = DefaultProductExport,
            columnFilters = ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
        )

        assertThat(response).isInstanceOf(Asynchronous::class.java)
    }

    @Test
    fun `exportProducts allows a concurrent async export for a different brand`() {
        val brandToken = brandBuilderProvider.get().build().token
        val otherBrandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        seedInProgressAsyncExportChunk(otherBrandToken, userToken)
        stubForAsyncExportDispatch()

        val response = service.exportProducts(
            brandToken = brandToken,
            userToken = userToken,
            productExport = DefaultProductExport,
            columnFilters = ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
        )

        assertThat(response).isInstanceOf(Asynchronous::class.java)
    }

    @Test
    fun `exportProducts allows a concurrent async export for a different user on the same brand`() {
        val brandToken = brandBuilderProvider.get().build().token
        val firstUserToken = Token.generate<USER>()
        val secondUserToken = Token.generate<USER>()
        seedInProgressAsyncExportChunk(brandToken, firstUserToken)
        stubForAsyncExportDispatch()

        val response = service.exportProducts(
            brandToken = brandToken,
            userToken = secondUserToken,
            productExport = DefaultProductExport,
            columnFilters = ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
        )

        assertThat(response).isInstanceOf(Asynchronous::class.java)
    }

    @Test
    fun `exportProducts returns synchronously without checking for an in-progress async export`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        seedInProgressAsyncExportChunk(brandToken, userToken)
        every { exportSizeChecker.isExportTooLarge(any()) } returns false
        every { shopPreferencesFetcher.get(any<Token<BRAND>>()) } returns ShopPreferences(useCustomProductSort = false)
        every { actionScopedBrandToken.getOrThrow() } returns ManuallySetBrandTokenForBulkUpload()
        every {
            bulkProductsExportGenerator.generate(any(), any(), any(), any(), any())
        } returns listOf<WritableSheet>()

        val response = service.exportProducts(
            brandToken = brandToken,
            userToken = userToken,
            productExport = DefaultProductExport,
            columnFilters = ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
        )

        assertThat(response).isInstanceOf(Synchronous::class.java)
    }

    @Test
    fun `submitRunForAsyncImport prepares a new pass for a pending dry run`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        val runToken = seedRevalidatableRun(brandToken, userToken, REVALIDATION_UPLOADED_IMAGE_COUNT)
        seedRowErrorAndOverview(runToken)
        val originalBatchToken = getBatchOperationToken(runToken)

        service.submitRunForAsyncImport(runToken, brandToken)

        val newBatchToken = getBatchOperationToken(runToken)
        assertThat(newBatchToken).isNotEqualTo(originalBatchToken)
        assertThat(getUploadedImageCount(runToken)).isEqualTo(REVALIDATION_UPLOADED_IMAGE_COUNT)
        assertThat(service.getBulkProductImportRunEntityLogs(brandToken, runToken)).isEmpty()
        assertThat(getRunOverview(runToken)).isNull()
    }

    @Test
    fun `dry run sheet replace and resubmit uses a new batch operation and preserves staged images`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        val runToken = seedRevalidatableRun(brandToken, userToken, REVALIDATION_UPLOADED_IMAGE_COUNT)

        service.submitRunForAsyncImport(runToken, brandToken)
        val firstPassBatchToken = getBatchOperationToken(runToken)
        setRunStatus(runToken, PENDING)

        every { brandBulkProductsFileStore.getDocumentId(runToken) } returns REPLACEMENT_DOCUMENT_ID
        service.updateImportRunDocument(
            brandToken = brandToken,
            bulkProductImportRunToken = runToken,
            inputStream = ByteArrayInputStream(byteArrayOf()),
        )

        service.submitRunForAsyncImport(runToken, brandToken)
        val secondPassBatchToken = getBatchOperationToken(runToken)

        assertThat(getDocumentId(runToken)).isEqualTo(REPLACEMENT_DOCUMENT_ID)
        assertThat(secondPassBatchToken).isNotEqualTo(firstPassBatchToken)
        assertThat(getUploadedImageCount(runToken)).isEqualTo(REVALIDATION_UPLOADED_IMAGE_COUNT)
    }

    @Test
    fun `committed import run rejects sheet replacement and resubmit`() {
        val brandToken = brandBuilderProvider.get().build().token
        val userToken = Token.generate<USER>()
        val runToken = seedRevalidatableRun(brandToken, userToken)

        service.submitRunForAsyncImport(runToken, brandToken, mode = COMMIT)
        setRunStatus(runToken, COMPLETE)

        assertThatThrownBy {
            service.submitRunForAsyncImport(runToken, brandToken)
        }.isBadRequest(IMPORT_RUN_ALREADY_IMPORTED_MESSAGE)

        assertThatThrownBy {
            service.updateImportRunDocument(
                brandToken = brandToken,
                bulkProductImportRunToken = runToken,
                inputStream = ByteArrayInputStream(byteArrayOf()),
            )
        }.isBadRequest(CANNOT_MODIFY_IMPORTED_RUN_MESSAGE)
    }

    private fun seedRevalidatableRun(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        uploadedImageCount: Long = 0L,
    ): Token<BULK_PRODUCT_IMPORT_RUN> {
        val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        transactor.callPrimary { session ->
            val batchOp = dbBatchOperationFactory.create(session, userToken)
            val dbRun = dbBulkProductImportRunFactory.create(
                session = session,
                token = runToken,
                documentId = SEED_RUN_DOCUMENT_ID,
                brandToken = brandToken,
                userToken = userToken,
                type = BULK_UPLOADER,
                batchOperationToken = batchOp.token,
                mode = DRY_RUN,
            )
            dbRun.uploadedImageCount = uploadedImageCount
        }
        return runToken
    }

    private fun seedRowErrorAndOverview(runToken: Token<BULK_PRODUCT_IMPORT_RUN>) {
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbBulkProductImportRunLogFactory.createRowErrorLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                rowNumber = ERROR_ROW_NUMBER,
                error = BulkImportError(
                    localizedMessage = PRODUCT_NAME_TOO_LONG_ERROR,
                    englishMessage = PRODUCT_NAME_TOO_LONG_ERROR,
                ),
            )
            dbBulkProductImportRunOverviewFactory.create(
                session = session,
                bulkProductImportRun = dbRun,
                productsCreatedCount = 0L,
                productsDraftCreatedCount = 0L,
                productsUpdatedCount = 0L,
                productsUnchangedCount = 0L,
                productsWithErrorsCount = 1L,
                productsDeletedCount = 0L,
                productsWithWarningsCount = 0L,
                productsWithQualityIssuesCount = 0L,
                fileIsInvalid = false,
            )
        }
    }

    private fun seedErrorWarningAndSuccessLogs(runToken: Token<BULK_PRODUCT_IMPORT_RUN>) {
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbBulkProductImportRunLogFactory.createRowErrorLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                rowNumber = ERROR_ROW_NUMBER,
                rowKey = LOG_ROW_KEY,
                error = BulkImportError(
                    localizedMessage = LOCALIZED_CELL_ERROR,
                    englishMessage = ENGLISH_CELL_ERROR,
                ),
                errorColumnIdentifier = ERROR_COLUMN_IDENTIFIER,
            )
            dbBulkProductImportRunLogFactory.createRowWarningLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                rowNumber = ERROR_ROW_NUMBER + 1,
                rowKey = LOG_ROW_KEY,
                statusMessage = LOCALIZED_WARNING,
            )
            dbBulkProductImportRunLogFactory.createRowSuccessLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                rowNumber = ERROR_ROW_NUMBER + 2,
                rowKey = LOG_ROW_KEY,
                rootEntityToken = LOG_ROOT_ENTITY_TOKEN,
                action = ENTITY_CREATED,
            )
        }
    }

    private fun seedTruncationNoteAndFileError(runToken: Token<BULK_PRODUCT_IMPORT_RUN>) {
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbBulkProductImportRunLogFactory.createRowWarningLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                rowNumber = TRUNCATION_ROW_NUMBER,
                statusMessage = LOCALIZED_TRUNCATION_NOTE,
                englishStatusMessage = ENGLISH_TRUNCATION_NOTE,
            )
            dbBulkProductImportRunLogFactory.createFileErrorLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                error = BulkImportError(
                    localizedMessage = LOCALIZED_FILE_ERROR,
                    englishMessage = ENGLISH_FILE_ERROR,
                ),
            )
        }
    }

    private fun entityLogRowNumbers(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): List<Int?> = service.getBulkProductImportRunEntityLogs(brandToken, runToken).map { it.rowNumber }

    private fun groupedLogRowNumbers(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): List<Int?> = service.getGroupedBulkProductImportRunLogs(brandToken, runToken).map { it.rowNumberStart }

    private fun getBatchOperationToken(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): Token<BATCH_OPERATION> {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findByToken(session, runToken).batchOperationToken!!
        }
    }

    private fun getUploadedImageCount(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): Long {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findByToken(session, runToken).uploadedImageCount
        }
    }

    private fun getDocumentId(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): String {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findByToken(session, runToken).documentId
        }
    }

    private fun getRunOverview(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): BulkProductImportRunOverview? {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsBulkProductImportRunQueries.findBulkOverviewCountsForImportRuns(
                session = session,
                dbRuns = listOf(CatalogsBulkProductImportRunQueries.findByToken(session, runToken)),
            ).singleOrNull()?.let { overview ->
                BulkProductImportRunOverview(
                    productsWithErrorsCount = overview.productsWithErrorsCount,
                )
            }
        }
    }

    private fun setRunStatus(
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        status: com.faire.proto.data.BulkProductImportRun.ImportStatus,
    ) {
        transactor.callPrimary { session ->
            val dbRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbRun.status = status
            session.update(dbRun)
        }
    }
}
