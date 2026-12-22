package com.faire.catalogs.bulk_products

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunkProcessor
import com.faire.catalogs.bulk_products.service.ChangedRowsDetector
import com.faire.catalogs.bulk_products.service.InvalidOptionalCellDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.PastShipDatePreorderDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataParser
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationTable
import com.faire.catalogs.products.api.ProductOptionFulfillmentPreferencesAccessor
import com.faire.catalogs.proto.CreateProductRequest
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
import com.faire.core.protos.ProductCustomizationsV2Converter
import com.faire.core.time.TestClock
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.product.BrandProductUpdate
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
private const val ENGRAVING_NAME = "Engraving"
private const val INSTRUCTIONS = "Tell us what to engrave"
private const val CHARGE_CENTS = 500L
private const val CHAR_LIMIT = 40L

private object BulkProductsSheetProductChunkProcessorCustomizationsV2TestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsSheetProductChunkProcessorCustomizationsV2Test {
    @MiskTestModule
    private val module = BulkProductsSheetProductChunkProcessorCustomizationsV2TestModule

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

    private val parserFactory: ProductOrOptionDataParser.Factory = mockk()

    private val importLogger = RecordingImportLogger()

    private val usaCharge = ProductCustomizationAdditionalCharge(
        geoConstraint = USA_GEOCONSTRAINT,
        additionalCharge = FaireMoney(amountCents = CHARGE_CENTS, currency = "USD"),
    )

    private val engravingV2 = ProductCustomizationsV2(
        additionalCharges = listOf(usaCharge),
        minOrderQuantity = 0L,
        required = false,
        customizations = listOf(
            ProductCustomizationV2(
                type = CustomizationType.TEXT,
                retailerInputMaxChars = CHAR_LIMIT,
                active = true,
                fieldName = ENGRAVING_NAME,
            ),
        ),
        instructions = INSTRUCTIONS,
    )

    private val engravingV1 = ProductCustomization(
        type = CustomizationType.TEXT,
        fieldName = ENGRAVING_NAME,
        retailerInputMaxChars = CHAR_LIMIT,
        active = true,
        required = false,
        minOrderQuantity = 0L,
        additionalCharges = listOf(usaCharge),
        instructions = INSTRUCTIONS,
    )

    @Test
    fun `creates a product with the resolved customizationsV2 and no legacy customizations`() {
        val brandToken = brandBuilderProvider.get().build().token
        val row = newProductRow()

        processChunk(
            brandToken = brandToken,
            row = row,
            product = ChunkProcessorTestProducts.newProduct(brandToken, NEW_PRODUCT_NAME)
                .withResolvedCustomizationsV2(engravingV2),
        )

        assertWroteCustomizationsV2(requestRecorder.takeRequests(CreateProductRequest::class).single().product!!)
        val createdProductToken = importLogger.createdProducts.single().productToken
        assertThat(findCustomizations(createdProductToken)).containsExactly(
            SavedCustomization(active = true, required = false, chargeCents = listOf(CHARGE_CENTS)),
        )
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `updates a product with the resolved customizationsV2 and no legacy customizations`() {
        val brandToken = brandBuilderProvider.get().build().token
        val product = seedExistingProduct(brandToken)
        val productToken = product.token!!.toToken<PRODUCT>()
        val row = editRow(product)

        processChunk(brandToken = brandToken, row = row, product = product.withResolvedCustomizationsV2(engravingV2))

        assertWroteCustomizationsV2(requestRecorder.takeRequests(UpdateProductRequest::class).single().product!!)
        assertThat(findCustomizations(productToken)).containsExactly(
            SavedCustomization(active = true, required = false, chargeCents = listOf(CHARGE_CENTS)),
        )
        assertThat(importLogger.updatedProducts).containsExactly(row to productToken)
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `updates a product with the resolved legacy customizations and no customizationsV2`() {
        val brandToken = brandBuilderProvider.get().build().token
        val product = seedExistingProduct(brandToken)
        val row = editRow(product)

        processChunk(brandToken = brandToken, row = row, product = product.copy(customizations = listOf(engravingV1)))

        with(requestRecorder.takeRequests(UpdateProductRequest::class).single().product!!) {
            assertThat(customizationsV2).isNull()
            assertThat(customizations).containsExactly(engravingV1)
        }
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `does not write customizationsV2 on a dry run`() {
        val brandToken = brandBuilderProvider.get().build().token
        val product = seedExistingProduct(brandToken)
        val row = editRow(product)

        processChunk(
            brandToken = brandToken,
            row = row,
            product = product.withResolvedCustomizationsV2(engravingV2),
            importMode = DRY_RUN,
        )

        assertThat(requestRecorder.takeRequests(UpdateProductRequest::class)).isEmpty()
        assertThat(findCustomizations(product.token!!.toToken())).isEmpty()
    }

    private fun assertWroteCustomizationsV2(requestProduct: BrandProductUpdate) {
        with(requestProduct) {
            assertThat(customizationsV2).isEqualTo(engravingV2)
            assertThat(customizations).isEqualTo(ProductCustomizationsV2Converter.v2ToV1(customizationsV2!!))
        }
    }

    private fun findCustomizations(productToken: Token<PRODUCT>): List<SavedCustomization> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogProductCustomizationTable) { customizations ->
                addEq(customizations.productToken, productToken)
            }.list().map { customization ->
                SavedCustomization(
                    active = customization.active,
                    required = customization.required,
                    chargeCents = customization.additionalChargeAmounts.map { it.amountMinor },
                )
            }
        }
    }

    private fun seedExistingProduct(brandToken: Token<BRAND>): Product {
        return productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .build(brandToken)
    }

    private fun newProductRow(): ProductOrOptionDataRow = ProductOrOptionDataRow(
        rowNumber = 0,
        productOrOptionData = ProductOrOptionData(
            name = NEW_PRODUCT_NAME,
            status = ProductOrOptionStatus.PUBLISHED,
        ),
        rowGroupHasErrors = false,
    )

    private fun editRow(product: Product): ProductOrOptionDataRow = ProductOrOptionDataRow(
        rowNumber = 0,
        productOrOptionData = ProductOrOptionData(
            existingProduct = product,
            token = product.token,
            status = ProductOrOptionStatus.PUBLISHED,
        ),
        rowGroupHasErrors = false,
    )

    private fun processChunk(
        brandToken: Token<BRAND>,
        row: ProductOrOptionDataRow,
        product: Product,
        importMode: Mode = COMMIT,
    ) {
        scriptParseResult(product)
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

    private fun scriptParseResult(product: Product) {
        val parseResult = ProductOrOptionDataParser.ParseResult(
            product = product,
            inventoryMapping = mapOf(),
            prepacks = listOf(),
            productOptionMapping = mapOf(SINGLE_ROW_OPTION_KEY to 0),
            prepackMapping = mapOf(),
            reducedTaxRate = null,
            productAttributesModified = false,
            warnings = listOf(),
            customLeadTimeRange = null,
            existingCustomLeadTimeRange = null,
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
            customLeadTimeWriter = mockk(relaxed = true),
            inventoryIdempotenceTokenComputerFactory = inventoryIdempotenceTokenComputerFactory,
        )
    }
}

private data class SavedCustomization(val active: Boolean, val required: Boolean, val chargeCents: List<Long>)

private fun Product.withResolvedCustomizationsV2(customizationsV2: ProductCustomizationsV2): Product = copy(
    customizationsV2 = customizationsV2,
    customizations = ProductCustomizationsV2Converter.v2ToV1(customizationsV2),
)
