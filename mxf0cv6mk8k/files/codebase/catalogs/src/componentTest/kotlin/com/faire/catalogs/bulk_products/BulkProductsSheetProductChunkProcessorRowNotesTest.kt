package com.faire.catalogs.bulk_products

import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_MISSING_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunkProcessor
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.ImportException
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.InvalidOptionalCellDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.PastShipDatePreorderDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataParser
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.SheetLogger
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.products.api.ProductOptionFulfillmentPreferencesAccessor
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.ReducedTaxRate
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val PRODUCT_NAME = "Brand New Product"
private const val VALIDATION_NOTE = "Saved as Draft: missing prices"
private const val PARSER_NOTE = "Inventory was changed"
private const val PARSER_ERROR = "Invalid wholesale price"
private const val TAX_PROFILE_ERROR = "Tax profile service unavailable"
private const val LOG_LIMIT = 100

private object BulkProductsSheetProductChunkProcessorRowNotesTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsSheetProductChunkProcessorRowNotesTest {
    @MiskTestModule
    private val module = BulkProductsSheetProductChunkProcessorRowNotesTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var importRunLogFactory: DbBulkProductImportRunLogFactory

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var productOptionFulfillmentPreferencesAccessor: ProductOptionFulfillmentPreferencesAccessor

    @Inject
    private lateinit var actionScoper: ActionScoper

    private val requestRecorder by lazy { CatalogsCRUDApiRequestRecorder(catalogsCRUDApiHelper) }

    private val row = ProductOrOptionDataRow(
        rowNumber = 2,
        productOrOptionData = ProductOrOptionData(name = PRODUCT_NAME, status = ProductOrOptionStatus.PUBLISHED),
        rowGroupHasErrors = false,
    )

    @Test
    fun `dry run writes the notes of a group that would be saved`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val (brandToken, runToken) = seedImportRun()

        process(brandToken, runToken, bufferRowNotes = true, parserFails = false)

        assertThat(requestRecorder.takeRequests(CreateProductRequest::class)).isEmpty()
        assertThat(findLogs(runToken)).containsExactlyInAnyOrder(
            LogLine(ROW_WARNING, VALIDATION_NOTE),
            LogLine(ROW_WARNING, PARSER_NOTE),
            LogLine(ROW_WARNING, stringTranslator.get("xlsx_bulk_uploader.warning.saved_as_draft_missing_image")),
        )
    }

    @Test
    fun `dry run writes no notes for a group that ends in an error`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val (brandToken, runToken) = seedImportRun()

        process(brandToken, runToken, bufferRowNotes = true, parserFails = true)

        assertThat(findLogs(runToken)).containsExactly(LogLine(ERROR_INVALID_ROW, PARSER_ERROR))
    }

    @Test
    fun `validation only import writes the notes of a group that would be saved`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val (brandToken, runToken) = seedImportRun()

        process(brandToken, runToken, bufferRowNotes = true, parserFails = false, importType = VALIDATION_ONLY)

        assertThat(findLogs(runToken)).containsExactlyInAnyOrder(
            LogLine(ROW_WARNING, VALIDATION_NOTE),
            LogLine(ROW_WARNING, PARSER_NOTE),
        )
    }

    @Test
    fun `dry run writes notes as they are logged when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val (brandToken, runToken) = seedImportRun()

        process(brandToken, runToken, bufferRowNotes = false, parserFails = false)

        assertThat(findLogs(runToken)).containsExactlyInAnyOrder(
            LogLine(ROW_WARNING, VALIDATION_NOTE),
            LogLine(ROW_WARNING, PARSER_NOTE),
            LogLine(ROW_WARNING, stringTranslator.get("xlsx_bulk_uploader.warning.saved_as_draft_missing_image")),
        )
    }

    @Test
    fun `dry run keeps the notes of a group that ends in an error when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val (brandToken, runToken) = seedImportRun()

        process(brandToken, runToken, bufferRowNotes = false, parserFails = true)

        assertThat(findLogs(runToken)).containsExactlyInAnyOrder(
            LogLine(ROW_WARNING, VALIDATION_NOTE),
            LogLine(ERROR_INVALID_ROW, PARSER_ERROR),
        )
    }

    @Test
    fun `commit creates the product with an idempotence token for the pass and first row`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val (brandToken, runToken) = seedImportRun()
        val batchOperationToken = Token.generate<BATCH_OPERATION>()

        process(
            brandToken,
            runToken,
            bufferRowNotes = true,
            parserFails = false,
            importMode = COMMIT,
            batchOperationToken = batchOperationToken,
        )

        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.idempotenceToken)
            .isEqualTo("bulk-import:${batchOperationToken.id}:${row.rowNumber}")
        assertThat(findLogs(runToken).map { it.status }).contains(ROW_SUCCESS)
    }

    @Test
    fun `commit creates the product without an idempotence token when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val (brandToken, runToken) = seedImportRun()

        process(brandToken, runToken, bufferRowNotes = false, parserFails = false, importMode = COMMIT)

        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.idempotenceToken)
            .isNull()
    }

    @Test
    fun `a retry in the same pass after a failure that follows the create reuses the create idempotence token`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val (brandToken, runToken) = seedImportRun()
        val batchOperationToken = Token.generate<BATCH_OPERATION>()

        repeat(2) {
            assertThatThrownBy {
                process(
                    brandToken,
                    runToken,
                    bufferRowNotes = true,
                    parserFails = false,
                    importMode = COMMIT,
                    batchOperationToken = batchOperationToken,
                    taxProfileWriteFails = true,
                )
            }.hasMessage(TAX_PROFILE_ERROR)
        }

        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).map { it.product?.idempotenceToken })
            .containsExactly(
                "bulk-import:${batchOperationToken.id}:${row.rowNumber}",
                "bulk-import:${batchOperationToken.id}:${row.rowNumber}",
            )
        assertThat(findLogs(runToken)).isEmpty()
    }

    @Test
    fun `a commit in a new pass creates the product with that pass's idempotence token`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val (brandToken, runToken) = seedImportRun()
        val batchOperationTokens = listOf(Token.generate<BATCH_OPERATION>(), Token.generate<BATCH_OPERATION>())

        for (batchOperationToken in batchOperationTokens) {
            process(
                brandToken,
                runToken,
                bufferRowNotes = true,
                parserFails = false,
                importMode = COMMIT,
                batchOperationToken = batchOperationToken,
            )
        }

        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).map { it.product?.idempotenceToken })
            .containsExactlyElementsOf(batchOperationTokens.map { "bulk-import:${it.id}:${row.rowNumber}" })
    }

    private fun process(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        bufferRowNotes: Boolean,
        parserFails: Boolean,
        importType: ImportType = BULK_UPLOADER,
        importMode: Mode = DRY_RUN,
        batchOperationToken: Token<BATCH_OPERATION> = Token.generate(),
        taxProfileWriteFails: Boolean = false,
    ) {
        actionScoper.with(mapOf()) {
            buildProcessor(brandToken, parserFails, taxProfileWriteFails).processProductRowChunks(
                productOrOptionDataRows = listOf(row),
                brandToken = brandToken,
                importRunToken = Token.generate(),
                batchOperationToken = batchOperationToken,
                importRunType = importType,
                submittedByUserToken = null,
                importLogger = SheetLogger(
                    runToken = runToken,
                    bufferRowNotes = bufferRowNotes,
                    transactor = transactor,
                    importRunLogFactory = importRunLogFactory,
                    stringTranslator = stringTranslator,
                    sharedErrorSheetArgsResolver = mockk { every { resolve(any(), any()) } returns null },
                ),
                importMode = importMode,
                productCreationSource = null,
            )
        }
    }

    private fun buildProcessor(
        brandToken: Token<BRAND>,
        parserFails: Boolean,
        taxProfileWriteFails: Boolean,
    ): BulkProductsSheetProductChunkProcessor {
        val parser = mockk<ProductOrOptionDataParser> {
            if (parserFails) {
                every { parse(any()) } throws ImportException(
                    BulkImportError(englishMessage = PARSER_ERROR, localizedMessage = PARSER_ERROR),
                )
            } else {
                every { parse(any()) } returns ProductOrOptionDataParser.ParseResult(
                    product = ChunkProcessorTestProducts.newProduct(brandToken, PRODUCT_NAME),
                    inventoryMapping = mapOf(),
                    prepacks = listOf(),
                    productOptionMapping = mapOf(),
                    prepackMapping = mapOf(),
                    reducedTaxRate = ReducedTaxRate.entries.first().takeIf { taxProfileWriteFails },
                    productAttributesModified = false,
                    warnings = listOf(0 to BulkImportError(englishMessage = PARSER_NOTE, localizedMessage = PARSER_NOTE)),
                    customLeadTimeRange = null,
                    existingCustomLeadTimeRange = null,
                )
            }
        }
        return BulkProductsSheetProductChunkProcessor(
            transactor = transactor,
            settings = settings,
            wireAdapter = wireAdapter,
            stringTranslator = stringTranslator,
            bulkProductImportValidationApplier = mockk {
                every { validate(any(), any(), any(), any(), any()) } answers {
                    arg<ImportLogger>(3).logRowWarning(
                        arg<List<ProductOrOptionDataRow>>(2).first(),
                        BulkImportError(englishMessage = VALIDATION_NOTE, localizedMessage = VALIDATION_NOTE),
                    )
                    false
                }
            },
            bulkImportImageMatcher = mockk {
                every {
                    reconcileImagesAndLogAnyErrors(any(), any(), any(), any(), any(), any(), any(), any(), any())
                } returns ReconciledImages(processingWarnings = setOf(IMAGE_MISSING_SAVE_AS_DRAFT))
            },
            changedRowsDetector = mockk(relaxed = true),
            productOrOptionDataParserFactory = mockk {
                every { create(any(), any()) } returns parser
            },
            productInformationEnhancer = mockk(relaxed = true),
            bulkProductPriceIncreaseChecker = mockk(relaxed = true),
            catalogsCRUDApiHelper = requestRecorder.helper,
            productOptionFulfillmentPreferencesAccessor = productOptionFulfillmentPreferencesAccessor,
            inventoryServiceClient = mockk(relaxed = true),
            catalogsServiceMigratingBulkProductEditorApisClient = mockk(relaxed = true) {
                if (taxProfileWriteFails) {
                    every { updateProductTaxProfile(any()) } throws IllegalStateException(TAX_PROFILE_ERROR)
                }
            },
            pastShipDatePreorderDraftFallbackResolver = PastShipDatePreorderDraftFallbackResolver(clock, stringTranslator),
            invalidOptionalCellDraftFallbackResolver = InvalidOptionalCellDraftFallbackResolver(stringTranslator),
            productTaxProfileReader = mockk(relaxed = true),
            internalBrandTaxRatesClient = mockk(relaxed = true),
            customLeadTimeWriter = mockk(relaxed = true),
            inventoryIdempotenceTokenComputerFactory = mockk(relaxed = true),
        )
    }

    private fun seedImportRun(): Pair<Token<BRAND>, Token<BULK_PRODUCT_IMPORT_RUN>> {
        val brandToken = brandBuilderProvider.get().build().token
        val runToken = transactor.callPrimary { session ->
            dbBulkProductImportRunFactory.create(
                session = session,
                token = Token.generate(),
                documentId = "test-doc",
                brandToken = brandToken,
                userToken = Token.generate<USER>(),
                type = BULK_UPLOADER,
                mode = DRY_RUN,
            ).token
        }
        return brandToken to runToken
    }

    private fun findLogs(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): List<LogLine> {
        return transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductImportRunLogQueries.findEntityLevelLogsByBulkProductImportRun(
                session = session,
                importRunId = CatalogsBulkProductImportRunQueries.findIdByToken(session, runToken),
                limit = LOG_LIMIT,
                lastRowNum = null,
                lastId = null,
                fileLevelNotesAtRunLevel = false,
            ).map { LogLine(it.status, it.statusMessage) }
        }
    }

    private data class LogLine(val status: ImportStatus, val statusMessage: String?)
}
