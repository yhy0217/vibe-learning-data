package com.faire.catalogs.bulk_products

import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_MATCHED_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunkProcessor
import com.faire.catalogs.bulk_products.service.InvalidOptionalCellDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.PastShipDatePreorderDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataParser
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.products.api.ProductOptionFulfillmentPreferencesAccessor
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.cache.WireAdapter
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_IMAGE_MATCHED
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.Image
import com.faire.proto.data.Product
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

private const val PRODUCT_NAME = "Brand New Product"
private const val MATCHED_IMAGE_KEY = "bc-01.jpg"

private object BulkProductsSheetProductChunkProcessorMatchedImageDraftTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsSheetProductChunkProcessorMatchedImageDraftTest {
    @MiskTestModule
    private val module = BulkProductsSheetProductChunkProcessorMatchedImageDraftTestModule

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
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var productOptionFulfillmentPreferencesAccessor: ProductOptionFulfillmentPreferencesAccessor

    @Inject
    private lateinit var actionScoper: ActionScoper

    private val requestRecorder by lazy { CatalogsCRUDApiRequestRecorder(catalogsCRUDApiHelper, callThrough = false) }

    private val importLogger = RecordingImportLogger()

    @Test
    fun `converts a published new product to Draft with the matched-photo note when a stay-draft photo is attached`() {
        val row = newProductRow(ProductOrOptionStatus.PUBLISHED)

        processChunk(row, matchedImageReconciledImages())

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.DRAFT)
        assertThat(importLogger.rowErrorThrowables).isEmpty()
        val (warningRow, warning) = matchedImageNotes().single()
        assertThat(warningRow).isEqualTo(row)
        with(warning) {
            assertThat(englishMessage).isEqualTo("Saved as Draft: photos were matched by file name")
            assertThat(code).isEqualTo(DRAFT_IMAGE_MATCHED)
            assertThat(columnIdentifier).isNull()
        }
    }

    @Test
    fun `logs the matched-photo note on a dry run without creating the product`() {
        val row = newProductRow(ProductOrOptionStatus.PUBLISHED)

        processChunk(row, matchedImageReconciledImages(), importMode = DRY_RUN)

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.DRAFT)
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class)).isEmpty()
        assertThat(matchedImageNotes().map { (warningRow, _) -> warningRow }).containsExactly(row)
    }

    @Test
    fun `keeps a sheet-Draft product Draft with one matched-photo note when a stay-draft photo is attached`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val row = newProductRow(ProductOrOptionStatus.DRAFT)

        processChunk(row, matchedImageReconciledImages())

        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.DRAFT)
        assertThat(matchedImageNotes().map { (warningRow, _) -> warningRow }).containsExactly(row)
        assertThat(importLogger.createdProducts.single().draftOrigin)
            .isEqualTo(BulkProductImportRunLog.DraftOrigin.REQUESTED)
    }

    @Test
    fun `converts a published new product to a system Draft with one matched-photo note when core improvements are on`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val row = newProductRow(ProductOrOptionStatus.PUBLISHED)

        processChunk(row, matchedImageReconciledImages())

        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.DRAFT)
        assertThat(matchedImageNotes().map { (warningRow, _) -> warningRow }).containsExactly(row)
        assertThat(importLogger.createdProducts.single().draftOrigin)
            .isEqualTo(BulkProductImportRunLog.DraftOrigin.SYSTEM)
    }

    @Test
    fun `keeps a published new product published without a matched-photo note when no image warning is set`() {
        val row = newProductRow(ProductOrOptionStatus.PUBLISHED)

        processChunk(row, ReconciledImages())

        assertThat(row.productOrOptionData.status).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product?.lifecycleState)
            .isEqualTo(Product.LifecycleState.PUBLISHED)
        assertThat(matchedImageNotes()).isEmpty()
    }

    private fun processChunk(row: ProductOrOptionDataRow, reconciledImages: ReconciledImages, importMode: Mode = COMMIT) {
        val brandToken = brandBuilderProvider.get().build().token
        actionScoper.with(mapOf()) {
            buildProcessor(brandToken, reconciledImages).processProductRowChunks(
                productOrOptionDataRows = listOf(row),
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

    private fun buildProcessor(
        brandToken: Token<BRAND>,
        reconciledImages: ReconciledImages,
    ): BulkProductsSheetProductChunkProcessor {
        val parser = mockk<ProductOrOptionDataParser> {
            every { parse(any()) } answers {
                val isDraft = firstArg<List<ProductOrOptionData>>().first().status == ProductOrOptionStatus.DRAFT
                val lifecycleState = if (isDraft) Product.LifecycleState.DRAFT else Product.LifecycleState.PUBLISHED
                parseResultFor(Product(name = PRODUCT_NAME, brandToken = brandToken.id, lifecycleState = lifecycleState))
            }
        }
        return BulkProductsSheetProductChunkProcessor(
            transactor = transactor,
            settings = settings,
            wireAdapter = wireAdapter,
            stringTranslator = stringTranslator,
            bulkProductImportValidationApplier = mockk(relaxed = true),
            bulkImportImageMatcher = mockk {
                every {
                    reconcileImagesAndLogAnyErrors(any(), any(), any(), any(), any(), any(), any(), any(), any())
                } returns reconciledImages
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
            catalogsServiceMigratingBulkProductEditorApisClient = mockk(relaxed = true),
            pastShipDatePreorderDraftFallbackResolver = PastShipDatePreorderDraftFallbackResolver(clock, stringTranslator),
            invalidOptionalCellDraftFallbackResolver = InvalidOptionalCellDraftFallbackResolver(stringTranslator),
            productTaxProfileReader = mockk(relaxed = true),
            internalBrandTaxRatesClient = mockk(relaxed = true),
            customLeadTimeWriter = mockk(relaxed = true),
            inventoryIdempotenceTokenComputerFactory = mockk(relaxed = true),
        )
    }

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

    private fun newProductRow(status: ProductOrOptionStatus): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(name = PRODUCT_NAME, status = status),
            rowGroupHasErrors = false,
        )
    }

    private fun matchedImageNotes(): List<Pair<ProductOrOptionDataRow, BulkImportError>> {
        return importLogger.rowWarningErrors.filter { (_, warning) -> warning.code == DRAFT_IMAGE_MATCHED }
    }

    private fun matchedImageReconciledImages(): ReconciledImages {
        return ReconciledImages(
            images = mapOf(MATCHED_IMAGE_KEY to Image(url = "https://cdn.example.com/$MATCHED_IMAGE_KEY", sequence = 0L)),
            processingWarnings = setOf(IMAGE_MATCHED_SAVE_AS_DRAFT),
        )
    }
}
