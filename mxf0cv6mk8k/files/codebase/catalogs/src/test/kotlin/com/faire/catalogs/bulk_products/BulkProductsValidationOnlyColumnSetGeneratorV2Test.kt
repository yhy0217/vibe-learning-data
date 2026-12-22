package com.faire.catalogs.bulk_products

import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FULFILLMENT_BARCODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.column_definition_builders.service.ColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.export_column_templates.service.ValidationOnlyColumnExportTemplate
import com.faire.catalogs.bulk_products.export_column_templates.service.WeightsAndDimsExportTemplate
import com.faire.catalogs.bulk_products.service.BrandBulkProductsColumnSetGenerator.Companion.PRODUCT_NAME_MAX_LENGTH
import com.faire.catalogs.bulk_products.service.BulkProductBrandCurrencyCalculator
import com.faire.catalogs.bulk_products.service.BulkProductsValidationOnlyColumnSetGeneratorV2
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.KeyColumnProvider
import com.faire.catalogs.bulk_products.service.ManuallySetBrandTokenForBulkUpload
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatusConverter
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatusTranslationProvider
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.ProductNameMaxLengthResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.product.ProductsTableDatabaseConstraints.NAME_MAX_LENGTH
import com.faire.settings.Settings
import com.faire.xlsx.columns.EditableIntegerColumn
import com.faire.xlsx.columns.EditablePriceColumn
import com.faire.xlsx.columns.EditableStringColumn
import com.faire.xlsx.columns.filters.ExportColumnFilters
import com.faire.xlsx.result.XlsxResult
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Optional

/**
 * Tests for [BulkProductsValidationOnlyColumnSetGeneratorV2] to ensure proper fallback behavior.
 *
 * This test verifies that:
 * 1. Columns overridden in the child class return the child's implementation
 * 2. Columns NOT overridden in the child fall back to the parent's implementation (not null)
 * 3. The fallback mechanism works correctly across the inheritance chain
 */
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsValidationOnlyColumnSetGeneratorV2Test {
    private lateinit var generator: BulkProductsValidationOnlyColumnSetGeneratorV2
    private val stringTranslator: StringTranslator = mockk(relaxed = true)
    private val productOrOptionStatusTranslationProvider: ProductOrOptionStatusTranslationProvider = mockk(relaxed = true)
    private val productOrOptionStatusesConverter: ProductOrOptionStatusConverter = mockk(relaxed = true)
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings = mockk(relaxed = true)
    private val localeKeyProvider: ActionScoped<LocaleKey> = mockk(relaxed = true)
    private val moneyFormatter: MoneyFormatter = mockk(relaxed = true)
    private val clock: Clock = mockk(relaxed = true)
    private val bulkProductBrandCurrencyCalculator: BulkProductBrandCurrencyCalculator = mockk(relaxed = true)
    private val brandReducedRateManager: InternalBrandTaxRatesClient = mockk(relaxed = true)
    private val brandTokenProvider: ActionScoped<Optional<Token<BRAND>>> = mockk(relaxed = true)
    private val actionScopedManuallySetBrandTokenForBulkUpload:
        ActionScoped<Optional<ManuallySetBrandTokenForBulkUpload>> = mockk(relaxed = true)
    private val settings: Settings = mockk(relaxed = true)
    private val productNameMaxLengthResolver: ProductNameMaxLengthResolver = mockk()
    private val keyColumnProvider: KeyColumnProvider = mockk(relaxed = true)
    private val onboardingColumnDefinitionBuilders: Map<ProductColumnIdentifier, ColumnDefinitionBuilder<ProductOrOptionData>> =
        mapOf()
    private val validationOnlyColumnExportTemplate: ValidationOnlyColumnExportTemplate = mockk(relaxed = true)
    private val weightsAndDimsExportTemplate: WeightsAndDimsExportTemplate = mockk(relaxed = true)
    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setup() {
        // Setup common mocks
        every { bulkProductBrandCurrencyCalculator.get(any()) } returns CurrencyUnit.USD
        every { stringTranslator.get(any<String>()) } returns "Test String"
        every { stringTranslator.get(any<String>(), any<Any>()) } returns "Test String"
        every { brandTokenProvider.getIfInScope() } returns Optional.of(brandToken)
        every { actionScopedManuallySetBrandTokenForBulkUpload.getIfInScope() } returns Optional.empty()
        every { brandReducedRateManager.getReducedRatesForBrand(any()) } returns listOf()
        every { productNameMaxLengthResolver.maxLength(any()) } returns NAME_MAX_LENGTH
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true

        generator = BulkProductsValidationOnlyColumnSetGeneratorV2(
            stringTranslator = stringTranslator,
            productOrOptionStatusTranslationProvider = productOrOptionStatusTranslationProvider,
            productOrOptionStatusesConverter = productOrOptionStatusesConverter,
            bulkUploaderLocalizedStrings = bulkUploaderLocalizedStrings,
            localeKeyProvider = localeKeyProvider,
            moneyFormatter = moneyFormatter,
            clock = clock,
            bulkProductBrandCurrencyCalculator = bulkProductBrandCurrencyCalculator,
            internalBrandTaxRatesClient = brandReducedRateManager,
            brandTokenProvider = brandTokenProvider,
            actionScopedManuallySetBrandTokenForBulkUpload = actionScopedManuallySetBrandTokenForBulkUpload,
            settings = settings,
            productNameMaxLengthResolver = productNameMaxLengthResolver,
            keyColumnProvider = keyColumnProvider,
            onboardingColumnDefinitionBuilders = onboardingColumnDefinitionBuilders,
            validationOnlyColumnExportTemplate = validationOnlyColumnExportTemplate,
            weightsAndDimsExportTemplate = weightsAndDimsExportTemplate,
            fulfilledByFaireOutOfStockPreferencesResolver = mockk(relaxed = true),
        )
    }

    @Test
    fun `child overridden columns return child implementation`() {
        // SKU is explicitly handled in the child class
        val columnDefinition = generator.getColumnDefinitionForColumnIdentifier(
            identifier = SKU,
            columnIndex = 0,
            exportColumnFilters = null,
        )

        assertThat(columnDefinition).isNotNull()
        assertThat(columnDefinition).isInstanceOf(EditableStringColumn::class.java)
        assertThat(columnDefinition?.identifier).isEqualTo(SKU)
    }

    @Test
    fun `fulfillment barcode column returns child implementation`() {
        val columnDefinition = generator.getColumnDefinitionForColumnIdentifier(
            identifier = FULFILLMENT_BARCODE,
            columnIndex = 0,
            exportColumnFilters = null,
        )

        assertThat(columnDefinition).isNotNull()
        assertThat(columnDefinition).isInstanceOf(EditableStringColumn::class.java)
        val stringColumn = columnDefinition as EditableStringColumn<*>
        assertThat(stringColumn.identifier).isEqualTo(FULFILLMENT_BARCODE)
        assertThat(stringColumn.maxValueLength).isNull()
    }

    @Test
    fun `child overridden price columns return child implementation`() {
        // USD_PRICE_WHOLESALE is explicitly handled in the child class
        val columnDefinition = generator.getColumnDefinitionForColumnIdentifier(
            identifier = USD_PRICE_WHOLESALE,
            columnIndex = 0,
            exportColumnFilters = null,
        )

        assertThat(columnDefinition).isNotNull()
        assertThat(columnDefinition).isInstanceOf(EditablePriceColumn::class.java)
        assertThat(columnDefinition?.identifier).isEqualTo(USD_PRICE_WHOLESALE)
    }

    @Test
    fun `price columns round extra decimals when core improvements are enabled`() {
        val columnDefinition = generator.getColumnDefinitionForColumnIdentifier(
            identifier = USD_PRICE_WHOLESALE,
            columnIndex = 0,
            exportColumnFilters = null,
        )

        val result = columnDefinition!!.readAndValidate("29.995")

        assertThat(result).isInstanceOf(XlsxResult.Success::class.java)
        assertThat((result as XlsxResult.Success).value.value).isEqualTo(moneyOf(30_00L, CurrencyUnit.USD))
    }

    @Test
    fun `price columns keep strict parsing when core improvements are disabled`() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns false
        val columnDefinition = generator.getColumnDefinitionForColumnIdentifier(
            identifier = USD_PRICE_WHOLESALE,
            columnIndex = 0,
            exportColumnFilters = null,
        )

        assertThat(columnDefinition!!.readAndValidate("29.995")).isInstanceOf(XlsxResult.Failure::class.java)
        assertThat(columnDefinition.readAndValidate("not a price")).isInstanceOf(XlsxResult.Failure::class.java)
    }

    @Test
    fun `MXN price columns return child implementation`() {
        every { bulkProductBrandCurrencyCalculator.get(any()) } returns CurrencyUnit.of("MXN")

        val wholesaleColumn = generator.getColumnDefinitionForColumnIdentifier(
            identifier = MXN_PRICE_WHOLESALE,
            columnIndex = 0,
            exportColumnFilters = null,
        )
        val retailColumn = generator.getColumnDefinitionForColumnIdentifier(
            identifier = MXN_PRICE_RETAIL,
            columnIndex = 0,
            exportColumnFilters = null,
        )
        val testerColumn = generator.getColumnDefinitionForColumnIdentifier(
            identifier = MXN_TESTER_PRICE,
            columnIndex = 0,
            exportColumnFilters = null,
        )

        assertThat(wholesaleColumn).isInstanceOf(EditablePriceColumn::class.java)
        assertThat(wholesaleColumn?.identifier).isEqualTo(MXN_PRICE_WHOLESALE)
        assertThat((wholesaleColumn as EditablePriceColumn<*>).isHidden).isFalse()
        assertThat(retailColumn?.identifier).isEqualTo(MXN_PRICE_RETAIL)
        assertThat(testerColumn?.identifier).isEqualTo(MXN_TESTER_PRICE)
    }

    @Test
    fun `child overridden case quantity returns child implementation`() {
        // CASE_QUANTITY is explicitly handled in the child class
        val columnDefinition = generator.getColumnDefinitionForColumnIdentifier(
            identifier = CASE_QUANTITY,
            columnIndex = 0,
            exportColumnFilters = null,
        )

        assertThat(columnDefinition).isNotNull()
        assertThat(columnDefinition).isInstanceOf(EditableIntegerColumn::class.java)
        assertThat(columnDefinition?.identifier).isEqualTo(CASE_QUANTITY)
    }

    @Test
    fun `parent only columns fall back to parent implementation and do not return null`() {
        // PRODUCT_TOKEN is NOT handled in the child class but IS handled in the parent
        val columnDefinition = generator.getColumnDefinitionForColumnIdentifier(
            identifier = PRODUCT_TOKEN,
            columnIndex = 0,
            exportColumnFilters = null,
        )

        // This assertion fails if the child returns null instead of delegating to parent
        assertThat(columnDefinition).isNotNull()
        assertThat(columnDefinition).isInstanceOf(EditableStringColumn::class.java)
        assertThat(columnDefinition?.identifier).isEqualTo(PRODUCT_TOKEN)
    }

    @Test
    fun `parent only inventory columns fall back to parent implementation`() {
        // ON_HAND_INVENTORY is NOT handled in the child class but IS handled in the parent
        val columnDefinition = generator.getColumnDefinitionForColumnIdentifier(
            identifier = ON_HAND_INVENTORY,
            columnIndex = 0,
            exportColumnFilters = null,
        )

        // Should fall back to parent, not return null
        assertThat(columnDefinition).isNotNull()
        assertThat(columnDefinition).isInstanceOf(EditableIntegerColumn::class.java)
        assertThat(columnDefinition?.identifier).isEqualTo(ON_HAND_INVENTORY)
    }

    @Test
    fun `customization instructions column max length matches product editor bulk upload constant`() {
        val columnDefinition = generator.getColumnDefinitionForColumnIdentifier(
            identifier = CUSTOMIZATION_INSTRUCTIONS,
            columnIndex = 0,
            exportColumnFilters = null,
        )

        assertThat(columnDefinition).isNotNull()
        assertThat(columnDefinition).isInstanceOf(EditableStringColumn::class.java)
        val stringColumn = columnDefinition as EditableStringColumn<*>
        assertThat(stringColumn.identifier).isEqualTo(CUSTOMIZATION_INSTRUCTIONS)
        assertThat(stringColumn.maxValueLength)
            .isEqualTo(ProductColumnIdentifier.CUSTOMIZATION_INSTRUCTIONS_MAX_LENGTH)
    }

    @Test
    fun `product name column accepts names up to catalog max length`() {
        assertThat(PRODUCT_NAME_MAX_LENGTH).isEqualTo(NAME_MAX_LENGTH)

        with(productNameColumn()) {
            assertThat(maxValueLength).isEqualTo(PRODUCT_NAME_MAX_LENGTH)
            assertThat(readAndValidate("a".repeat(61))).isInstanceOf(XlsxResult.Success::class.java)
            assertThat(readAndValidate("a".repeat(PRODUCT_NAME_MAX_LENGTH)))
                .isInstanceOf(XlsxResult.Success::class.java)
        }
    }

    @Test
    fun `product name column rejects names longer than catalog max length`() {
        val result = productNameColumn().readAndValidate("a".repeat(PRODUCT_NAME_MAX_LENGTH + 1))

        assertThat(result).isInstanceOf(XlsxResult.Failure::class.java)
    }

    @Test
    fun `product name column uses catalog max length from export filters when action scope has no brand token`() {
        every { brandTokenProvider.getIfInScope() } returns Optional.empty()
        every { productNameMaxLengthResolver.maxLength(null) } returns ProductNameMaxLengthResolver.LEGACY_MAX_LENGTH
        every { productNameMaxLengthResolver.maxLength(brandToken) } returns NAME_MAX_LENGTH

        val columnDefinition = generator.getColumnDefinitionForColumnIdentifier(
            identifier = PRODUCT_NAME,
            columnIndex = 0,
            exportColumnFilters = ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
        ) as EditableStringColumn<*>

        assertThat(columnDefinition.maxValueLength).isEqualTo(NAME_MAX_LENGTH)
        assertThat(columnDefinition.readAndValidate("a".repeat(61))).isInstanceOf(XlsxResult.Success::class.java)
    }

    @Test
    fun `product name column uses catalog max length from manually set brand token when action scope and filters have none`() {
        every { brandTokenProvider.getIfInScope() } returns Optional.empty()
        every { actionScopedManuallySetBrandTokenForBulkUpload.getIfInScope() } returns Optional.of(
            ManuallySetBrandTokenForBulkUpload(token = brandToken),
        )
        every { productNameMaxLengthResolver.maxLength(null) } returns ProductNameMaxLengthResolver.LEGACY_MAX_LENGTH
        every { productNameMaxLengthResolver.maxLength(brandToken) } returns NAME_MAX_LENGTH

        val columnDefinition = generator.getColumnDefinitionForColumnIdentifier(
            identifier = PRODUCT_NAME,
            columnIndex = 0,
            exportColumnFilters = null,
        ) as EditableStringColumn<*>

        assertThat(columnDefinition.maxValueLength).isEqualTo(NAME_MAX_LENGTH)
        assertThat(columnDefinition.readAndValidate("a".repeat(61))).isInstanceOf(XlsxResult.Success::class.java)
    }

    @Test
    fun `product name column uses legacy max length when core improvements are disabled`() {
        every { productNameMaxLengthResolver.maxLength(any()) } returns ProductNameMaxLengthResolver.LEGACY_MAX_LENGTH

        with(productNameColumn()) {
            assertThat(maxValueLength).isEqualTo(ProductNameMaxLengthResolver.LEGACY_MAX_LENGTH)
            assertThat(readAndValidate("a".repeat(ProductNameMaxLengthResolver.LEGACY_MAX_LENGTH)))
                .isInstanceOf(XlsxResult.Success::class.java)
            assertThat(readAndValidate("a".repeat(ProductNameMaxLengthResolver.LEGACY_MAX_LENGTH + 1)))
                .isInstanceOf(XlsxResult.Failure::class.java)
        }
    }

    private fun productNameColumn(): EditableStringColumn<ProductOrOptionData> {
        val columnDefinition = generator.getColumnDefinitionForColumnIdentifier(
            identifier = PRODUCT_NAME,
            columnIndex = 0,
            exportColumnFilters = null,
        )

        assertThat(columnDefinition).isInstanceOf(EditableStringColumn::class.java)
        return columnDefinition as EditableStringColumn<ProductOrOptionData>
    }
}
