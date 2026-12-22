package com.faire.catalogs.bulk_products

import com.faire.api.isInstanceOf
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.actions.definitions.client.CatalogsServiceMigratingBulkProductEditorApisClient
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_TESTER_PRICE
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkProductImportValidationApplier
import com.faire.catalogs.bulk_products.service.BulkProductPriceIncreaseChecker
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_MISSING_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunkProcessor
import com.faire.catalogs.bulk_products.service.ChangedRowsDetector
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.InvalidOptionalCell
import com.faire.catalogs.bulk_products.service.InvalidOptionalCellDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.PastShipDatePreorderDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.ProductOptionSorter
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataParser
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.ProductSheetParser
import com.faire.catalogs.bulk_products.service.PublishOnlyCatalogCheck
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.products.api.ProductOptionFulfillmentPreferencesAccessor
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product.ProductInformationEnhancer
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.NAME_TOO_LONG
import com.faire.product.exceptions.ProductValidationException.Type.ORDER_BY_DATE_IS_IN_THE_PAST
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_CANNOT_BE_BACKORDERED
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE
import com.faire.product.exceptions.ProductValidationException.Type.RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_INVALID_VALUE
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariationMap
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.scope.ActionScoped
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone.UTC
import org.junit.jupiter.api.Test
import java.util.Optional

private const val INVALID_TESTER_PRICE = "abc"
private const val TESTER_PRICE_HEADER = "Tester Price (USD)"
private const val VALID_TESTER_PRICE_CENTS = 500L

private object BulkProductsSheetProductChunkProcessorDraftFallbackTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsSheetProductChunkProcessorDraftFallbackTest {
    @MiskTestModule
    private val module = BulkProductsSheetProductChunkProcessorDraftFallbackTestModule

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
    private lateinit var productVariationOptionNamesProvider: ProductVariationOptionNamesProvider

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var productOptionFulfillmentPreferencesAccessor: ProductOptionFulfillmentPreferencesAccessor

    @Inject
    private lateinit var actionScoper: ActionScoper

    private val requestRecorder by lazy { CatalogsCRUDApiRequestRecorder(catalogsCRUDApiHelper, callThrough = false) }

    private val importLogger = RecordingImportLogger()

    private fun buildProcessor(
        productOrOptionDataParserFactory: ProductOrOptionDataParser.Factory = mockk(relaxed = true),
        productInformationEnhancer: ProductInformationEnhancer = mockk(relaxed = true),
        bulkImportImageMatcher: BulkImportImageMatcher = mockk(relaxed = true),
        changedRowsDetector: ChangedRowsDetector = mockk(relaxed = true),
        bulkProductImportValidationApplier: BulkProductImportValidationApplier = mockk(relaxed = true),
    ): BulkProductsSheetProductChunkProcessor {
        return BulkProductsSheetProductChunkProcessor(
            transactor = transactor,
            settings = settings,
            wireAdapter = wireAdapter,
            stringTranslator = stringTranslator,
            bulkProductImportValidationApplier = bulkProductImportValidationApplier,
            bulkImportImageMatcher = bulkImportImageMatcher,
            changedRowsDetector = changedRowsDetector,
            productOrOptionDataParserFactory = productOrOptionDataParserFactory,
            productInformationEnhancer = productInformationEnhancer,
            bulkProductPriceIncreaseChecker = mockk<BulkProductPriceIncreaseChecker>(relaxed = true),
            catalogsCRUDApiHelper = requestRecorder.helper,
            productOptionFulfillmentPreferencesAccessor = productOptionFulfillmentPreferencesAccessor,
            inventoryServiceClient = mockk<InventoryServiceClient>(relaxed = true),
            catalogsServiceMigratingBulkProductEditorApisClient = mockk<CatalogsServiceMigratingBulkProductEditorApisClient>(
                relaxed = true,
            ),
            pastShipDatePreorderDraftFallbackResolver = PastShipDatePreorderDraftFallbackResolver(clock, stringTranslator),
            invalidOptionalCellDraftFallbackResolver = InvalidOptionalCellDraftFallbackResolver(stringTranslator),
            productTaxProfileReader = mockk(relaxed = true),
            internalBrandTaxRatesClient = mockk(relaxed = true),
            customLeadTimeWriter = mockk(relaxed = true),
            inventoryIdempotenceTokenComputerFactory = mockk<InventoryIdempotenceTokenComputer.Factory>(relaxed = true),
        )
    }

    private val processor by lazy { buildProcessor() }

    @Test
    fun `logs saved as draft warning after create when images are missing`() {
        val brandToken = brandBuilderProvider.get().build().token
        val product = Product(name = "Brand New Product", brandToken = brandToken.id)
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = brandToken,
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(
                baseProduct = product,
                reconciledImages = ReconciledImages(
                    processingWarnings = setOf(IMAGE_MISSING_SAVE_AS_DRAFT),
                ),
            ),
        )

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.DRAFT)
        assertThat(importLogger.rowErrorThrowables).isEmpty()
        assertThat(importLogger.rowWarnings).contains(
            row to stringTranslator.get("xlsx_bulk_uploader.warning.saved_as_draft_missing_image"),
        )
    }

    @Test
    fun `dry run logs saved as draft warning without creating the product when images are missing`() {
        val brandToken = brandBuilderProvider.get().build().token
        val product = Product(name = "Brand New Product", brandToken = brandToken.id)
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = brandToken,
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(
                baseProduct = product,
                reconciledImages = ReconciledImages(
                    processingWarnings = setOf(IMAGE_MISSING_SAVE_AS_DRAFT),
                ),
            ),
            importMode = DRY_RUN,
        )

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class)).isEmpty()
        assertThat(importLogger.rowErrorThrowables).isEmpty()
        assertThat(importLogger.rowWarnings).containsExactly(
            row to stringTranslator.get("xlsx_bulk_uploader.warning.saved_as_draft_missing_image"),
        )
    }

    @Test
    fun `does not log saved as draft warning when create fails`() {
        requestRecorder.throwException(CreateProductRequest::class) {
            ProductValidationException(
                type = PRE_ORDERABLE_CANNOT_BE_BACKORDERED,
                debugMessage = "Product that is preorderable cannot be backordered",
            )
        }
        val product = Product(name = "Brand New Product")
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(
                baseProduct = product,
                reconciledImages = ReconciledImages(
                    processingWarnings = setOf(IMAGE_MISSING_SAVE_AS_DRAFT),
                ),
            ),
        )

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class)).hasSize(1)
        assertThat(importLogger.rowErrorThrowables).isNotEmpty()
        assertThat(importLogger.rowWarnings).isEmpty()
    }

    @Test
    fun `creates as draft when the first missing-image row is deleted`() {
        val brandToken = brandBuilderProvider.get().build().token
        val product = Product(name = "Brand New Product", brandToken = brandToken.id)
        val deletedRow = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.DELETED,
            ),
            rowGroupHasErrors = false,
        )
        val publishedRow = ProductOrOptionDataRow(
            rowNumber = 1,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = brandToken,
            rows = listOf(deletedRow, publishedRow),
            processor = buildDraftAwareParseResultProcessor(
                baseProduct = product,
                reconciledImages = ReconciledImages(
                    processingWarnings = setOf(IMAGE_MISSING_SAVE_AS_DRAFT),
                ),
            ),
        )

        assertThat(deletedRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DELETED)
        assertThat(publishedRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.DRAFT)
        assertThat(importLogger.rowErrorThrowables).isEmpty()
        assertThat(importLogger.rowWarnings).contains(
            publishedRow to stringTranslator.get("xlsx_bulk_uploader.warning.saved_as_draft_missing_image"),
        )
    }

    @Test
    fun `persists system origin and conversion copy for a published missing-image create when the setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val brandToken = brandBuilderProvider.get().build().token
        val product = Product(name = "Brand New Product", brandToken = brandToken.id)
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = brandToken,
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(
                baseProduct = product,
                reconciledImages = ReconciledImages(
                    processingWarnings = setOf(IMAGE_MISSING_SAVE_AS_DRAFT),
                ),
            ),
        )

        assertThat(importLogger.rowWarnings).contains(
            row to stringTranslator.get("xlsx_bulk_uploader.warning.saved_as_draft_missing_image"),
        )
        assertThat(importLogger.createdProducts).isNotEmpty()
        assertThat(importLogger.createdProducts).allMatch { created ->
            created.isDraft && created.draftOrigin == BulkProductImportRunLog.DraftOrigin.SYSTEM
        }
    }

    @Test
    fun `creates a system draft for a dropped tester price and notes the original value`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val brandToken = brandBuilderProvider.get().build().token
        val product = Product(name = "Brand New Product", brandToken = brandToken.id)
        val row = publishedNewProductRow(product)
        row.productOrOptionData.invalidOptionalCells = listOf(
            InvalidOptionalCell(
                columnIdentifier = USD_TESTER_PRICE,
                columnDisplayName = TESTER_PRICE_HEADER,
                value = INVALID_TESTER_PRICE,
            ),
        )

        processChunk(
            brandToken = brandToken,
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(baseProduct = product),
        )

        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.DRAFT)
        assertThat(row.productOrOptionData.testerPrice).isNull()
        assertTesterPriceDraftNote(row, importLogger.rowWarningErrors, stringTranslator)
        assertThat(importLogger.createdProducts.single().draftOrigin)
            .isEqualTo(BulkProductImportRunLog.DraftOrigin.SYSTEM)
    }

    @Test
    fun `creates a draft with the valid Red tester price and notes the invalid Blue price`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val brandToken = brandBuilderProvider.get().build().token
        val product = Product(name = "Brand New Product", brandToken = brandToken.id)
        val rows = parseTesterPriceRows(publishedNewProductRow(product).productOrOptionData, importLogger, stringTranslator)
        val parser = testerPriceProductParser(product, brandToken, stringTranslator, productVariationOptionNamesProvider)

        processChunk(
            brandToken = brandToken,
            rows = rows,
            processor = buildProcessorWithParser(parser),
        )

        assertThat(importLogger.rowErrors.map { it.second }).isEmpty()
        assertThat(importLogger.rowErrorThrowables.map { it.second }).isEmpty()
        with(requestRecorder.takeRequests(CreateProductRequest::class).single().product!!) {
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
            assertThat(testerPrices.single().testerPrice?.amountCents).isEqualTo(VALID_TESTER_PRICE_CENTS)
            assertThat(options.map { it.variations.single().value_ }).containsExactly("Red", "Blue")
        }
        assertTesterPriceDraftNote(rows[1], importLogger.rowWarningErrors, stringTranslator)
    }

    @Test
    fun `creates a published row with a ship-by end date and no start as a system draft`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val brandToken = brandBuilderProvider.get().build().token
        val product = Product(name = "Brand New Product", brandToken = brandToken.id)
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
                shipByEndDate = DateTime(2016, 2, 10, 0, 0, UTC),
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = brandToken,
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(baseProduct = product),
        )

        assertThat(row.productOrOptionData.shipByEndDate).isNull()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.DRAFT)
        assertThat(importLogger.rowWarnings).contains(
            row to stringTranslator.get(
                BulkImportDraftIssueNotes.CONVERSION_INVALID_VALUE,
                mapOf(
                    "value" to "2016-02-10",
                    "column" to stringTranslator.get("xlsx_bulk_uploader.ship_by_end_header"),
                ),
            ),
        )
        assertThat(importLogger.createdProducts.single().draftOrigin)
            .isEqualTo(BulkProductImportRunLog.DraftOrigin.SYSTEM)
    }

    @Test
    fun `does not log a dropped optional cell note when validation rejects the group`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val brandToken = brandBuilderProvider.get().build().token
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = "Brand New Product",
                status = ProductOrOptionStatus.PUBLISHED,
                invalidOptionalCells = listOf(
                    InvalidOptionalCell(
                        columnIdentifier = ProductColumnIdentifier.PRODUCT_TYPE,
                        columnDisplayName = "Product Type",
                        value = "Not a product type",
                    ),
                ),
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = brandToken,
            rows = listOf(row),
            processor = buildProcessor(
                bulkProductImportValidationApplier = mockk {
                    every { validate(any(), any(), any(), any(), any()) } returns true
                },
            ),
        )

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class)).isEmpty()
        assertThat(importLogger.rowWarnings).isEmpty()
    }

    @Test
    fun `persists requested origin and requested copy for a sheet-Draft missing-image create when the setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val brandToken = brandBuilderProvider.get().build().token
        val product = Product(name = "Brand New Product", brandToken = brandToken.id)
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.DRAFT,
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = brandToken,
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(
                baseProduct = product,
                reconciledImages = ReconciledImages(
                    processingWarnings = setOf(IMAGE_MISSING_SAVE_AS_DRAFT),
                ),
            ),
        )

        assertThat(importLogger.rowWarnings).contains(
            row to stringTranslator.get("xlsx_bulk_uploader.warning.requested_draft_missing_image"),
        )
        assertThat(importLogger.createdProducts).isNotEmpty()
        assertThat(importLogger.createdProducts).allMatch { created ->
            created.isDraft && created.draftOrigin == BulkProductImportRunLog.DraftOrigin.REQUESTED
        }
    }

    @Test
    fun `drafts published siblings when a mixed missing-image group has a not-already-Draft row`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val brandToken = brandBuilderProvider.get().build().token
        val product = Product(name = "Brand New Product", brandToken = brandToken.id)
        val draftRow = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.DRAFT,
            ),
            rowGroupHasErrors = false,
        )
        val publishedRow = ProductOrOptionDataRow(
            rowNumber = 1,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = brandToken,
            rows = listOf(draftRow, publishedRow),
            processor = buildDraftAwareParseResultProcessor(
                baseProduct = product,
                reconciledImages = ReconciledImages(
                    processingWarnings = setOf(IMAGE_MISSING_SAVE_AS_DRAFT),
                ),
            ),
        )

        assertThat(draftRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(publishedRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(importLogger.rowWarnings).contains(
            draftRow to stringTranslator.get("xlsx_bulk_uploader.warning.saved_as_draft_missing_image"),
        )
        assertThat(importLogger.createdProducts).isNotEmpty()
        assertThat(importLogger.createdProducts).allMatch { created ->
            created.isDraft && created.draftOrigin == BulkProductImportRunLog.DraftOrigin.SYSTEM
        }
    }

    @Test
    fun `drafts the product for a past-ship-date preorder row when the setting is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val product = Product(
            brandToken = Token.generate<BRAND>().id,
            name = "Preorder Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val row = pastShipDatePreorderRow(product, preorderable = true)

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(product),
        )

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(row.productOrOptionData.optionStatus).isNull()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.DRAFT)
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `logs requested-draft copy for an already-Draft past-ship-date preorder when the setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val product = Product(
            brandToken = Token.generate<BRAND>().id,
            name = "Preorder Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val row = pastShipDatePreorderRow(product, preorderable = true, status = ProductOrOptionStatus.DRAFT)

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(product),
        )

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(importLogger.rowWarnings).contains(
            row to stringTranslator.get("xlsx_bulk_uploader.warning.requested_draft_past_ship_date"),
        )
        assertThat(importLogger.createdProducts).isNotEmpty()
        assertThat(importLogger.createdProducts).allMatch { created ->
            created.isDraft && created.draftOrigin == BulkProductImportRunLog.DraftOrigin.REQUESTED
        }
    }

    @Test
    fun `leaves a past-ship-date preorder row unchanged when the setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val product = Product(
            brandToken = Token.generate<BRAND>().id,
            name = "Preorder Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val row = pastShipDatePreorderRow(product, preorderable = true)

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(product),
        )

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(row.productOrOptionData.optionStatus).isNull()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.PUBLISHED)
    }

    @Test
    fun `leaves a future-ship-date preorder row unchanged`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val product = Product(
            brandToken = Token.generate<BRAND>().id,
            name = "Preorder Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val row = pastShipDatePreorderRow(product, preorderable = true, shipByStartDate = clock.currentDateTime().plusDays(5))

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(product),
        )

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(row.productOrOptionData.optionStatus).isNull()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.PUBLISHED)
    }

    @Test
    fun `leaves a preorder row with today's ship date unchanged`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val product = Product(
            brandToken = Token.generate<BRAND>().id,
            name = "Preorder Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val row = pastShipDatePreorderRow(
            product,
            preorderable = true,
            shipByStartDate = clock.currentDateTime().withTimeAtStartOfDay(),
        )

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(product),
        )

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(row.productOrOptionData.optionStatus).isNull()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.PUBLISHED)
    }

    @Test
    fun `drafts a non-preorder row with a past ship date`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val product = Product(
            brandToken = Token.generate<BRAND>().id,
            name = "Non-preorder Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val row = pastShipDatePreorderRow(product, preorderable = false)

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(product),
        )

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(row.productOrOptionData.optionStatus).isNull()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.DRAFT)
    }

    @Test
    fun `leaves a non-preorder row with a past ship date unchanged when core improvements are disabled`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val product = Product(
            brandToken = Token.generate<BRAND>().id,
            name = "Non-preorder Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val row = pastShipDatePreorderRow(product, preorderable = false)

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(product),
        )

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.PUBLISHED)
    }

    @Test
    fun `leaves a past-ship-date preorder row unchanged when its option was marked for deletion`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val product = Product(
            brandToken = Token.generate<BRAND>().id,
            name = "Preorder Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val row = pastShipDatePreorderRow(product, preorderable = true)
        row.productOrOptionData.optionStatus = ProductOrOptionStatus.DELETED

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(product),
        )

        // Catalogs never rejects a Deleted option in the first place, so the product must not be
        // drafted over it either.
        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(row.productOrOptionData.optionStatus).isEqualTo(ProductOrOptionStatus.DELETED)
    }

    @Test
    fun `leaves a past-ship-date preorder row unchanged when its option is already Unpublished`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val product = Product(
            brandToken = Token.generate<BRAND>().id,
            name = "Preorder Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val row = pastShipDatePreorderRow(product, preorderable = true)
        row.productOrOptionData.optionStatus = ProductOrOptionStatus.UNPUBLISHED

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(product),
        )

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(row.productOrOptionData.optionStatus).isEqualTo(ProductOrOptionStatus.UNPUBLISHED)
    }

    @Test
    fun `does not resurrect a row whose own status is already DELETED, even if it would otherwise qualify`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val product = Product(
            brandToken = Token.generate<BRAND>().id,
            name = "Preorder Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        // A second, non-deleted row keeps the chunk out of the all-rows-deleted fast path so the
        // fallback resolver actually runs.
        val deletedPreorderRow = pastShipDatePreorderRow(
            product,
            preorderable = true,
            rowNumber = 0,
            status = ProductOrOptionStatus.DELETED,
        )
        val otherRow = pastShipDatePreorderRow(
            product,
            preorderable = false,
            shipByStartDate = clock.currentDateTime().plusDays(5),
            rowNumber = 1,
        )

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(deletedPreorderRow, otherRow),
            processor = buildDraftAwareParseResultProcessor(product),
        )

        assertThat(deletedPreorderRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DELETED)
        assertThat(deletedPreorderRow.productOrOptionData.optionStatus).isNull()
        assertThat(otherRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(otherRow.productOrOptionData.optionStatus).isNull()
    }

    @Test
    fun `leaves a past-ship-date preorder row unchanged when its status is already Unpublished`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val product = Product(
            brandToken = Token.generate<BRAND>().id,
            name = "Preorder Product",
            lifecycleState = Product.LifecycleState.UNPUBLISHED,
        )
        val row = pastShipDatePreorderRow(product, preorderable = true, status = ProductOrOptionStatus.UNPUBLISHED)

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(product),
        )

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.UNPUBLISHED)
        assertThat(row.productOrOptionData.optionStatus).isNull()
    }

    @Test
    fun `leaves a past-ship-date preorder row unchanged when the status column is omitted on an existing Draft product`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val existingProduct = Product(
            token = Token.generate<PRODUCT>().id,
            brandToken = Token.generate<BRAND>().id,
            name = "Preorder Product",
            lifecycleState = Product.LifecycleState.DRAFT,
        )
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                existingProduct = existingProduct,
                token = existingProduct.token,
                name = existingProduct.name,
                preorderable = true,
                shipByStartDate = clock.currentDateTime().minusDays(5),
                // status/optionStatus intentionally omitted (null): this edit doesn't touch them.
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(existingProduct),
        )

        assertThat(row.productOrOptionData.status).isNull()
        assertThat(row.productOrOptionData.optionStatus).isNull()
    }

    @Test
    fun `drafts the product group when any row is a past-ship-date preorder`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val product = Product(
            brandToken = Token.generate<BRAND>().id,
            name = "Preorder Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val firstRow = pastShipDatePreorderRow(
            product,
            preorderable = false,
            shipByStartDate = clock.currentDateTime().plusDays(5),
            rowNumber = 0,
        )
        val secondRow = pastShipDatePreorderRow(product, preorderable = true, rowNumber = 1)

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(firstRow, secondRow),
            processor = buildDraftAwareParseResultProcessor(product),
        )

        assertThat(firstRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(firstRow.productOrOptionData.optionStatus).isNull()
        assertThat(secondRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(secondRow.productOrOptionData.optionStatus).isNull()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.DRAFT)
    }

    @Test
    fun `preserves a DELETED row's status while drafting the rest of a mixed chunk`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val product = Product(
            brandToken = Token.generate<BRAND>().id,
            name = "Preorder Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val deletedRow = pastShipDatePreorderRow(
            product,
            preorderable = false,
            rowNumber = 0,
            status = ProductOrOptionStatus.DELETED,
        )
        val preorderRow = pastShipDatePreorderRow(product, preorderable = true, rowNumber = 1)

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(deletedRow, preorderRow),
            processor = buildDraftAwareParseResultProcessor(product),
        )

        assertThat(deletedRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DELETED)
        assertThat(deletedRow.productOrOptionData.optionStatus).isNull()
        assertThat(preorderRow.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(preorderRow.productOrOptionData.optionStatus).isNull()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.DRAFT)
    }

    @Test
    fun `retries a new product as Draft with the same idempotence token when it fails a publish-only check`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        rejectNonDraftCreates(ORDER_BY_DATE_IS_IN_THE_PAST)
        val brandToken = brandBuilderProvider.get().build().token
        val product = Product(name = "Brand New Product", brandToken = brandToken.id)
        val row = publishedNewProductRow(product)

        processChunk(brandToken = brandToken, rows = listOf(row), processor = buildDraftAwareParseResultProcessor(product))

        val createRequests = requestRecorder.takeRequests(CreateProductRequest::class)
        assertThat(createRequests.map { it.product?.lifecycleState })
            .containsExactly(Product.LifecycleState.PUBLISHED, Product.LifecycleState.DRAFT)
        assertThat(createRequests.map { it.product?.idempotenceToken }.distinct().single()).isNotNull()
        assertThat(importLogger.rowErrorThrowables).isEmpty()
        assertThat(importLogger.rowWarningErrors)
            .contains(row to PublishOnlyCatalogCheck.PAST_ORDER_BY_DATE.warning(stringTranslator))
        with(importLogger.createdProducts.single()) {
            assertThat(isDraft).isTrue()
            assertThat(draftOrigin).isEqualTo(BulkProductImportRunLog.DraftOrigin.SYSTEM)
        }
    }

    @Test
    fun `fails a new product on a publish-only check without retrying when the setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        rejectNonDraftCreates(RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE)
        val brandToken = brandBuilderProvider.get().build().token
        val product = Product(name = "Brand New Product", brandToken = brandToken.id)
        val row = publishedNewProductRow(product)

        processChunk(brandToken = brandToken, rows = listOf(row), processor = buildDraftAwareParseResultProcessor(product))

        assertThat(requestRecorder.takeRequests(CreateProductRequest::class)).hasSize(1)
        assertThat(importLogger.rowErrorThrowables.single().second).isInstanceOf<ProductValidationException>()
        assertThat(importLogger.rowWarnings).isEmpty()
    }

    @Test
    fun `fails a new product without retrying when the catalog error is not a publish-only check`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        rejectNonDraftCreates(NAME_TOO_LONG)
        val brandToken = brandBuilderProvider.get().build().token
        val product = Product(name = "Brand New Product", brandToken = brandToken.id)
        val row = publishedNewProductRow(product)

        processChunk(brandToken = brandToken, rows = listOf(row), processor = buildDraftAwareParseResultProcessor(product))

        assertThat(requestRecorder.takeRequests(CreateProductRequest::class)).hasSize(1)
        assertThat(importLogger.rowErrorThrowables.single().second).isInstanceOf<ProductValidationException>()
        assertThat(importLogger.rowWarnings).isEmpty()
    }

    @Test
    fun `keeps an existing non-Draft product's status when an edit fails a publish-only check`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        rejectNonDraftUpdates(PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE)
        val existingProduct = Product(
            token = Token.generate<PRODUCT>().id,
            brandToken = Token.generate<BRAND>().id,
            name = "Existing Product",
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val row = editRow(existingProduct)

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(existingProduct, changedRowsDetector = allRowsChanged()),
        )

        assertThat(requestRecorder.takeRequests(UpdateProductRequest::class).map { it.product?.lifecycleState })
            .containsExactly(Product.LifecycleState.PUBLISHED)
        assertThat(importLogger.rowErrorThrowables.single().second).isInstanceOf<ProductValidationException>()
        assertThat(importLogger.rowWarnings).isEmpty()
    }

    @Test
    fun `retries an edit of an existing Draft product as Draft when publishing it fails a publish-only check`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        rejectNonDraftUpdates(RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE)
        val seededProduct = SeededProduct(token = Token.generate(), brandToken = Token.generate())
        val existingProduct = Product(
            token = seededProduct.token.id,
            brandToken = seededProduct.brandToken.id,
            name = "Existing Draft Product",
            lifecycleState = Product.LifecycleState.DRAFT,
            variationMap = ProductVariationMap(),
        )
        val row = editRow(existingProduct)

        processChunk(
            brandToken = seededProduct.brandToken,
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(existingProduct, changedRowsDetector = allRowsChanged()),
        )

        assertThat(requestRecorder.takeRequests(UpdateProductRequest::class).map { it.product?.lifecycleState })
            .containsExactly(Product.LifecycleState.PUBLISHED, Product.LifecycleState.DRAFT)
        assertThat(importLogger.rowErrorThrowables).isEmpty()
        assertThat(importLogger.rowWarningErrors)
            .contains(row to PublishOnlyCatalogCheck.PRICE_RATIO.warning(stringTranslator))
    }

    @Test
    fun `fails an edit of an existing Draft product on a publish-only check without retrying when the setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        rejectNonDraftUpdates(ORDER_BY_DATE_IS_IN_THE_PAST)
        val existingProduct = Product(
            token = Token.generate<PRODUCT>().id,
            brandToken = Token.generate<BRAND>().id,
            name = "Existing Draft Product",
            lifecycleState = Product.LifecycleState.DRAFT,
        )
        val row = editRow(existingProduct)

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildDraftAwareParseResultProcessor(existingProduct, changedRowsDetector = allRowsChanged()),
        )

        assertThat(requestRecorder.takeRequests(UpdateProductRequest::class).map { it.product?.lifecycleState })
            .containsExactly(Product.LifecycleState.PUBLISHED)
        assertThat(importLogger.rowErrorThrowables.single().second).isInstanceOf<ProductValidationException>()
        assertThat(importLogger.rowWarnings).isEmpty()
    }

    private fun rejectNonDraftCreates(type: ProductValidationException.Type) {
        requestRecorder.throwException(
            requestType = CreateProductRequest::class,
            criteria = { it.product?.lifecycleState != Product.LifecycleState.DRAFT },
        ) { ProductValidationException(type = type) }
    }

    private fun rejectNonDraftUpdates(type: ProductValidationException.Type) {
        requestRecorder.throwException(
            requestType = UpdateProductRequest::class,
            criteria = { it.product?.lifecycleState != Product.LifecycleState.DRAFT },
        ) { ProductValidationException(type = type) }
    }

    private fun allRowsChanged(): ChangedRowsDetector = mockk {
        every { detect(any(), any()) } returns setOf(0)
    }

    private fun publishedNewProductRow(product: Product): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )
    }

    private fun editRow(product: Product): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                existingProduct = product,
                token = product.token,
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )
    }

    private fun pastShipDatePreorderRow(
        product: Product,
        preorderable: Boolean,
        shipByStartDate: DateTime = clock.currentDateTime().minusDays(5),
        rowNumber: Int = 0,
        status: ProductOrOptionStatus = ProductOrOptionStatus.PUBLISHED,
    ): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(
            rowNumber = rowNumber,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = status,
                preorderable = preorderable,
                shipByStartDate = shipByStartDate,
            ),
            rowGroupHasErrors = false,
        )
    }

    private fun processChunk(
        brandToken: Token<BRAND>,
        rows: List<ProductOrOptionDataRow>,
        processor: BulkProductsSheetProductChunkProcessor = this.processor,
        importMode: Mode = COMMIT,
    ) {
        actionScoper.with(mapOf()) {
            processor.processProductRowChunks(
                productOrOptionDataRows = rows,
                brandToken = brandToken,
                importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>(),
                batchOperationToken = Token.generate<BATCH_OPERATION>(),
                importRunType = BULK_UPLOADER,
                submittedByUserToken = null,
                importLogger = importLogger,
                importMode = importMode,
                productCreationSource = null,
            )
        }
    }

    private fun buildDraftAwareParseResultProcessor(
        baseProduct: Product,
        reconciledImages: ReconciledImages = ReconciledImages(),
        changedRowsDetector: ChangedRowsDetector = mockk(relaxed = true),
    ): BulkProductsSheetProductChunkProcessor {
        val parser = mockk<ProductOrOptionDataParser> {
            every { parse(any()) } answers {
                val productOrOptionDataList = firstArg<List<ProductOrOptionData>>()
                val status = productOrOptionDataList.firstOrNull { it.status != ProductOrOptionStatus.DELETED }?.status
                    ?: productOrOptionDataList.first().status
                val lifecycleState = if (status == ProductOrOptionStatus.DRAFT) {
                    Product.LifecycleState.DRAFT
                } else {
                    Product.LifecycleState.PUBLISHED
                }
                parseResultFor(baseProduct.copy(lifecycleState = lifecycleState))
            }
        }
        return buildProcessorWithParser(parser, changedRowsDetector, reconciledImages)
    }

    private fun buildProcessorWithParser(
        parser: ProductOrOptionDataParser,
        changedRowsDetector: ChangedRowsDetector = mockk(relaxed = true),
        reconciledImages: ReconciledImages = ReconciledImages(),
    ): BulkProductsSheetProductChunkProcessor {
        return buildProcessor(
            productOrOptionDataParserFactory = mockk {
                every { create(any(), any()) } returns parser
            },
            productInformationEnhancer = mockk {
                every { enhanceProductWithTranslationOverrides(any(), any()) } answers { secondArg() }
            },
            bulkImportImageMatcher = mockk {
                every {
                    reconcileImagesAndLogAnyErrors(any(), any(), any(), any(), any(), any(), any(), any(), any())
                } returns reconciledImages
            },
            changedRowsDetector = changedRowsDetector,
        )
    }
}

private data class SeededProduct(val token: Token<PRODUCT>, val brandToken: Token<BRAND>)

private fun parseResultFor(product: Product): ProductOrOptionDataParser.ParseResult {
    return ProductOrOptionDataParser.ParseResult(
        product = product,
        inventoryMapping = mapOf(),
        prepacks = listOf(),
        productOptionMapping = mapOf(),
        prepackMapping = mapOf(),
        reducedTaxRate = null,
        productAttributesModified = false,
        warnings = listOf(),
        customLeadTimeRange = null,
        existingCustomLeadTimeRange = null,
    )
}

private fun parseTesterPriceRows(
    baseRow: ProductOrOptionData,
    logger: ImportLogger,
    stringTranslator: StringTranslator,
): List<ProductOrOptionDataRow> {
    val parser = ProductSheetParser(
        columnSetGeneratorProvider = BulkImportSheetTestSupport.columnSetGeneratorProvider(),
        keyColumnProvider = BulkImportSheetTestSupport.keyColumnProvider(),
        stringTranslator = stringTranslator,
    )
    val rows = listOf(
        listOf(OPTION_1_VALUE.value, USD_TESTER_PRICE.value),
        listOf("Red", "5"),
        listOf("Blue", INVALID_TESTER_PRICE),
    ).mapIndexed { rowIndex, values ->
        UnvalidatedRow(
            rowNumber = rowIndex + 1,
            cells = values.mapIndexed { columnIndex, value -> UnvalidatedCell(columnIndex, CellType.String, value) },
        )
    }
    val parsed = parser.validateAndParse(
        importType = BULK_UPLOADER,
        productSheet = UnvalidatedSheet(name = "Products", rows = rows),
        identifierRow = rows.first(),
        logger = logger,
        dropInvalidOptionalCells = true,
    )
    assertThat(parsed.errorRowNumbers).isEmpty()
    return parsed.sheet.rows.map { row ->
        ProductOrOptionDataRow(
            rowNumber = row.rowNumber,
            productOrOptionData = row.cells.fold(baseRow.copy(option1Name = "Color")) { data, cell -> cell.decorate(data) },
            rowGroupHasErrors = false,
        )
    }
}

private fun testerPriceProductParser(
    product: Product,
    brandToken: Token<BRAND>,
    stringTranslator: StringTranslator,
    productVariationOptionNamesProvider: ProductVariationOptionNamesProvider,
): ProductOrOptionDataParser {
    return ProductOrOptionDataParser(
        originalProduct = product,
        fileNamesToImages = mapOf(),
        brandTokenProvider = ActionScoped.of(Optional.of(brandToken)),
        localeKeyProvider = ActionScoped.of(LocaleKey.ENGLISH),
        stringTranslator = stringTranslator,
        geoSpecificPricing = mockk(),
        productVariationHelper = mockk(),
        settings = mockk(relaxed = true),
        taxonomyLoader = mockk(),
        attributeTokenLookupProvider = mockk(relaxed = true),
        productTypeRenameMapper = mockk(),
        productVariationOptionNamesProvider = productVariationOptionNamesProvider,
        brandCatalogLocaleKeyProvider = mockk<BrandCatalogLocaleKeyProvider> {
            every { getActiveBrandCatalogLocales(brandToken) } returns setOf(LocaleKey.ENGLISH)
            every { getDefaultLocaleKey(brandToken) } returns LocaleKey.ENGLISH
        },
        productOptionSorter = ProductOptionSorter(),
        productCustomizationResolver = mockk(relaxed = true),
    )
}

private fun assertTesterPriceDraftNote(
    row: ProductOrOptionDataRow,
    warnings: List<Pair<ProductOrOptionDataRow, BulkImportError>>,
    stringTranslator: StringTranslator,
) {
    val (notedRow, note) = warnings.single { it.second.code == DRAFT_INVALID_VALUE }
    assertThat(notedRow).isEqualTo(row)
    with(note) {
        assertThat(columnIdentifier).isEqualTo(USD_TESTER_PRICE.toString())
        assertThat(localizedMessage).isEqualTo(
            stringTranslator.get(
                BulkImportDraftIssueNotes.CONVERSION_INVALID_VALUE,
                mapOf("value" to INVALID_TESTER_PRICE, "column" to TESTER_PRICE_HEADER),
            ),
        )
    }
}
