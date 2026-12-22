package com.faire.catalogs.bulk_products

import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunkProcessor
import com.faire.catalogs.bulk_products.service.ChangedRowsDetector
import com.faire.catalogs.bulk_products.service.CustomLeadTimeRange
import com.faire.catalogs.bulk_products.service.CustomLeadTimeWriter
import com.faire.catalogs.bulk_products.service.InvalidOptionalCellDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.PastShipDatePreorderDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataParser
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.key
import com.faire.catalogs.products.api.ProductOptionFulfillmentPreferencesAccessor
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOM_LEAD_TIME_REQUIRES_ACTIVE_CUSTOMIZATIONS
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.Product
import com.faire.settings.Settings
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val NEW_PRODUCT_NAME = "Brand New Product"
private const val SINGLE_ROW_OPTION_KEY = ""
private const val CUSTOM_LEAD_TIME_NOT_SAVED_KEY = "xlsx_bulk_uploader.error.custom_lead_time_not_saved"

private object BulkProductsSheetProductChunkProcessorLeadTimeTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsSheetProductChunkProcessorLeadTimeTest {
    @MiskTestModule
    private val module = BulkProductsSheetProductChunkProcessorLeadTimeTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var changedRowsDetector: ChangedRowsDetector

    @Inject
    private lateinit var inventoryIdempotenceTokenComputerFactory: InventoryIdempotenceTokenComputer.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var productOptionFulfillmentPreferencesAccessor: ProductOptionFulfillmentPreferencesAccessor

    @Inject
    private lateinit var actionScoper: ActionScoper

    private val requestRecorder by lazy { CatalogsCRUDApiRequestRecorder(catalogsCRUDApiHelper) }

    private val productLeadTimeUpdater = FakeProductLeadTimeUpdater()

    private val parserFactory: ProductOrOptionDataParser.Factory = mockk()

    private val importLogger = RecordingImportLogger()

    @Test
    fun `sets the custom lead time without rewriting the product and reports the row as updated`() {
        val brandToken = brandBuilderProvider.get().build().token
        val product = seedExistingProduct(brandToken)
        val productToken = product.token!!.toToken<PRODUCT>()
        val row = editRow(product, customLeadTimeRange = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS)

        processChunk(brandToken = brandToken, row = row, product = product)

        assertThat(requestRecorder.takeRequests(UpdateProductRequest::class)).isEmpty()
        with(productLeadTimeUpdater.takeUpdates().single()) {
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(leadTimeConfig).isEqualTo(CustomLeadTimeRange.EIGHT_TO_TEN_DAYS.toLeadTimeConfig())
        }
        with(productLeadTimeUpdater.productLeadTimeOrNull(productToken)!!) {
            assertThat(lowerBoundLeadTimeDays).isEqualTo(8L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(10L)
        }
        assertThat(importLogger.updatedProducts).containsExactly(row to productToken)
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `does not call the lead time service when the sheet matches the existing override`() {
        val brandToken = brandBuilderProvider.get().build().token
        val product = seedExistingProduct(brandToken)
        val row = editRow(
            product,
            customLeadTimeRange = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS,
            existingCustomLeadTimeRange = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS,
        )

        processChunk(brandToken = brandToken, row = row, product = product)

        assertThat(productLeadTimeUpdater.takeUpdates()).isEmpty()
        assertThat(requestRecorder.takeRequests(UpdateProductRequest::class)).isEmpty()
        assertThat(importLogger.unchangedProducts).containsExactly(row to product.token!!.toToken<PRODUCT>())
        assertThat(importLogger.updatedProducts).isEmpty()
    }

    @Test
    fun `does not call the lead time service on a dry run`() {
        val brandToken = brandBuilderProvider.get().build().token
        val product = seedExistingProduct(brandToken)
        val row = editRow(product, customLeadTimeRange = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS)

        processChunk(brandToken = brandToken, row = row, product = product, importMode = DRY_RUN)

        assertThat(productLeadTimeUpdater.takeUpdates()).isEmpty()
        assertThat(productLeadTimeUpdater.productLeadTimeOrNull(product.token!!.toToken())).isNull()
        assertThat(importLogger.updatedProducts).isEmpty()
    }

    @Test
    fun `sets the custom lead time on a newly created product`() {
        val brandToken = brandBuilderProvider.get().build().token
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = NEW_PRODUCT_NAME,
                status = ProductOrOptionStatus.PUBLISHED,
                customLeadTimeRange = CustomLeadTimeRange.FOUR_TO_SEVEN_DAYS,
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = brandToken,
            row = row,
            product = ChunkProcessorTestProducts.newProduct(brandToken, NEW_PRODUCT_NAME),
        )

        val createdProductToken = importLogger.createdProducts.single().productToken
        with(productLeadTimeUpdater.takeUpdates().single()) {
            assertThat(productToken).isEqualTo(createdProductToken)
            assertThat(leadTimeConfig).isEqualTo(CustomLeadTimeRange.FOUR_TO_SEVEN_DAYS.toLeadTimeConfig())
        }
        assertThat(productLeadTimeUpdater.productLeadTimeOrNull(createdProductToken)!!.lowerBoundLeadTimeDays)
            .isEqualTo(4L)
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `logs a distinct row error and reports the row unchanged when the lead time write is rejected`() {
        val brandToken = brandBuilderProvider.get().build().token
        val product = seedExistingProduct(brandToken)
        val productToken = product.token!!.toToken<PRODUCT>()
        productLeadTimeUpdater.throwException { ProductValidationException(CUSTOM_LEAD_TIME_REQUIRES_ACTIVE_CUSTOMIZATIONS) }
        val row = editRow(product, customLeadTimeRange = CustomLeadTimeRange.NINETY_PLUS_DAYS)

        processChunk(brandToken = brandToken, row = row, product = product)

        assertThat(requestRecorder.takeRequests(UpdateProductRequest::class)).isEmpty()
        val (loggedRows, error) = importLogger.rowErrors.single()
        assertThat(loggedRows).containsExactly(row)
        assertThat(error.key).isEqualTo(CUSTOM_LEAD_TIME_NOT_SAVED_KEY)
        assertThat(importLogger.rowErrorThrowables).isEmpty()
        assertThat(productLeadTimeUpdater.productLeadTimeOrNull(productToken)).isNull()
        assertThat(importLogger.unchangedProducts).containsExactly(row to productToken)
        assertThat(importLogger.updatedProducts).isEmpty()
    }

    private fun seedExistingProduct(brandToken: Token<BRAND>): Product {
        return productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .build(brandToken)
    }

    private fun editRow(
        product: Product,
        customLeadTimeRange: CustomLeadTimeRange?,
        existingCustomLeadTimeRange: CustomLeadTimeRange? = null,
    ): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                existingProduct = product,
                token = product.token,
                status = ProductOrOptionStatus.PUBLISHED,
                customLeadTimeRange = customLeadTimeRange,
                existingCustomLeadTimeRange = existingCustomLeadTimeRange,
            ),
            rowGroupHasErrors = false,
        )
    }

    private fun processChunk(
        brandToken: Token<BRAND>,
        row: ProductOrOptionDataRow,
        product: Product,
        importMode: Mode = COMMIT,
    ) {
        scriptParseResult(product, row.productOrOptionData)
        actionScoper.with(mapOf()) {
            buildProcessor().processProductRowChunks(
                productOrOptionDataRows = listOf(row),
                brandToken = brandToken,
                importRunToken = Token.generate(),
                batchOperationToken = Token.generate(),
                importRunType = BULK_UPLOADER,
                submittedByUserToken = null,
                importLogger = importLogger,
                importMode = importMode,
                productCreationSource = null,
            )
        }
    }

    private fun scriptParseResult(product: Product, productOrOptionData: ProductOrOptionData) {
        val parseResult = ProductOrOptionDataParser.ParseResult(
            product = product,
            inventoryMapping = mapOf(),
            prepacks = listOf(),
            productOptionMapping = mapOf(SINGLE_ROW_OPTION_KEY to 0),
            prepackMapping = mapOf(),
            reducedTaxRate = null,
            productAttributesModified = false,
            warnings = listOf(),
            customLeadTimeRange = productOrOptionData.customLeadTimeRange,
            existingCustomLeadTimeRange = productOrOptionData.existingCustomLeadTimeRange,
        )
        every { parserFactory.create(any(), any()) } returns mockk { every { parse(any()) } returns parseResult }
    }

    private fun buildProcessor(): BulkProductsSheetProductChunkProcessor {
        return BulkProductsSheetProductChunkProcessor(
            transactor = transactor,
            settings = settings,
            wireAdapter = wireAdapter,
            stringTranslator = stringTranslator,
            bulkProductImportValidationApplier = mockk(relaxed = true),
            bulkImportImageMatcher = mockk {
                every {
                    reconcileImagesAndLogAnyErrors(any(), any(), any(), any(), any(), any(), any(), any(), any())
                } returns ReconciledImages()
            },
            changedRowsDetector = changedRowsDetector,
            productOrOptionDataParserFactory = parserFactory,
            productInformationEnhancer = mockk {
                every { enhanceProductWithTranslationOverrides(any(), any()) } answers { secondArg() }
            },
            bulkProductPriceIncreaseChecker = mockk(relaxed = true),
            catalogsCRUDApiHelper = requestRecorder.helper,
            productOptionFulfillmentPreferencesAccessor = productOptionFulfillmentPreferencesAccessor,
            inventoryServiceClient = mockk(relaxed = true),
            catalogsServiceMigratingBulkProductEditorApisClient = mockk(relaxed = true),
            pastShipDatePreorderDraftFallbackResolver = PastShipDatePreorderDraftFallbackResolver(clock, stringTranslator),
            invalidOptionalCellDraftFallbackResolver = InvalidOptionalCellDraftFallbackResolver(stringTranslator),
            productTaxProfileReader = mockk(relaxed = true),
            internalBrandTaxRatesClient = mockk(relaxed = true),
            customLeadTimeWriter = CustomLeadTimeWriter(
                productLeadTimeUpdater = productLeadTimeUpdater,
                stringTranslator = stringTranslator,
            ),
            inventoryIdempotenceTokenComputerFactory = inventoryIdempotenceTokenComputerFactory,
        )
    }
}
