package com.faire.catalogs.bulk_products

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.service.BrandCatalogIterator
import com.faire.catalogs.bulk_products.service.BrandCatalogIterator.CatalogProductInfo
import com.faire.catalogs.bulk_products.service.BulkExportInformationSheetData
import com.faire.catalogs.bulk_products.service.BulkPrepackExporter
import com.faire.catalogs.bulk_products.service.BulkProductsColumnSetGenerator
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.IDENTIFIER_ROW_INDEX_V1
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.SortBy.NAME_ASC
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.CustomLeadTimeBounds
import com.faire.catalogs.bulk_products.service.CustomLeadTimeRange
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.catalogs.bulk_products.service.ProductOptionSorter
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductToProductOrOptionDataConverter
import com.faire.catalogs.products.api.ProductOptionFulfillmentPreferencesAccessor
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.CurrentUserEntity
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product.ProductOptionPriceConstraints
import com.faire.product.ProductVariationHelper
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.settings.Settings
import com.faire.settings.definitions.TypedFeatureSetting
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.EditableBooleanColumn
import com.faire.xlsx.columns.EditableConstrainedStringValueColumn
import com.faire.xlsx.columns.EditableIntegerColumn
import com.faire.xlsx.columns.EditableStringColumn
import com.faire.xlsx.columns.ReadOnlyStringColumn
import com.faire.xlsx.columns.filters.ExportColumnFilters
import com.faire.xlsx.rows.WritableRow
import com.faire.xlsx.sheets.SheetConfiguration
import com.faire.xlsx.sheets.WritableSheet
import com.faire.xlsx.sheets.validation.IntegerRangeValidation
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val INSTRUCTIONS_SHEET_NAME = "Instructions"
private const val PRODUCTS_SHEET_NAME = "Products"
private const val DEFINITIONS_SHEET_NAME = "Definitions"
private const val DATA_OPTIONS_SHEET_NAME = "DataOptions"
private const val TRUE_VALUE_STRING = "Yes"
private const val FALSE_VALUE_STRING = "No"
private const val FULFILLMENT_BARCODE_COLUMN_INDEX = 3
private const val CONTINUE_SELLING_OUT_OF_STOCK_COLUMN_INDEX = 4
private const val CUSTOM_LEAD_TIME_COLUMN_INDEX = 5
private const val CHAR_LIMIT_COLUMN_INDEX = 6
private const val FAIRE_MANAGED_ON_HAND_COLUMN_INDEX = 7

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsExportGeneratorTest {

    private val brandToken: Token<BRAND> = Token.generate()

    private val bulkProductsColumnSetGenerator: BulkProductsColumnSetGenerator = mockk(relaxed = true)
    private val brandCatalogIteratorFactory: BrandCatalogIterator.Factory = mockk(relaxed = true)
    private val bulkPrepackExporter: BulkPrepackExporter = mockk(relaxed = true)
    private val bulkExportInformationSheetData: BulkExportInformationSheetData = mockk(relaxed = true)
    private val settings: Settings = mockk(relaxed = true)
    private val transactor: Transactor = mockk(relaxed = true)
    private val stringTranslator: StringTranslator = mockk(relaxed = true)
    private val productToProductOrOptionDataConverter: ProductToProductOrOptionDataConverter = mockk(relaxed = true)
    private val productOptionSorter: ProductOptionSorter = mockk(relaxed = true)
    private val clock: Clock = mockk(relaxed = true)
    private val productOptionFulfillmentPreferencesAccessor: ProductOptionFulfillmentPreferencesAccessor =
        mockk(relaxed = true)
    private val productVariationOptionNamesProvider: ProductVariationOptionNamesProvider = mockk(relaxed = true)
    private val moneyFormatter: MoneyFormatter = mockk(relaxed = true)
    private val currentUserEntityProvider: ActionScopedOptional<CurrentUserEntity> = mockk(relaxed = true)
    private val productOptionPriceConstraints: ProductOptionPriceConstraints = mockk(relaxed = true)
    private val productVariationHelper: ProductVariationHelper = mockk(relaxed = true)
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider = mockk(relaxed = true)

    private val translatorForStrings: StringTranslator = buildTranslatorForLocalizedStrings()

    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings = run {
        every { brandCatalogLocaleKeyProvider.getDefaultLocaleKeyForCurrentSession() } returns LocaleKey.ENGLISH
        BulkUploaderLocalizedStrings(
            stringTranslator = translatorForStrings,
            sheetNames = mockk {
                every { instructions() } returns INSTRUCTIONS_SHEET_NAME
                every { tips() } returns "translated"
                every { productsBaseName(any()) } returns PRODUCTS_SHEET_NAME
                every { definitions() } returns DEFINITIONS_SHEET_NAME
                every { examples() } returns "translated"
                every { dataOptions() } returns DATA_OPTIONS_SHEET_NAME
            },
            productVariationOptionNamesProvider = productVariationOptionNamesProvider,
            moneyFormatter = moneyFormatter,
            currentUserEntityProvider = currentUserEntityProvider,
            productOptionPriceConstraints = productOptionPriceConstraints,
            productVariationHelper = productVariationHelper,
            brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
            settings = mockk(relaxed = true),
        )
    }

    private fun buildTranslatorForLocalizedStrings(): StringTranslator {
        val translator: StringTranslator = mockk(relaxed = true)
        every { translator.get(any<String>()) } returns "translated"
        every { translator.get(any<LocaleKey>(), any<String>()) } returns "translated"
        every { translator.get("xlsx_bulk_uploader.sheets.instructions") } returns INSTRUCTIONS_SHEET_NAME
        every { translator.get(any<LocaleKey>(), "xlsx_bulk_uploader.sheets.products") } returns PRODUCTS_SHEET_NAME
        every { translator.get("xlsx_bulk_uploader.sheets.definitions") } returns DEFINITIONS_SHEET_NAME
        every { translator.get("xlsx_bulk_uploader.sheets.data_options") } returns DATA_OPTIONS_SHEET_NAME
        every { translator.get("xlsx_bulk_uploader.editable_boolean_column.true_value") } returns TRUE_VALUE_STRING
        every { translator.get("xlsx_bulk_uploader.editable_boolean_column.false_value") } returns FALSE_VALUE_STRING
        return translator
    }

    private val instructionsSheet: WritableSheet = WritableSheet(
        name = INSTRUCTIONS_SHEET_NAME,
        rows = listOf(),
        configuration = SheetConfiguration(
            numHeaderRows = 1,
            columnDefinitions = listOf(),
            makeAllStringCellsReadOnly = true,
        ),
    )

    init {
        every { stringTranslator.get(any<String>()) } returns "translated"
        every { stringTranslator.get(any<String>(), any<Any>()) } returns "translated"
        every {
            settings.get(any<TypedFeatureSetting<Long, Unit>>())
        } returns 100L
        every {
            settings.get(any<TypedFeatureSetting<Int, Unit>>())
        } returns 100
        every {
            settings.get(any<Token<BRAND>>(), any<TypedFeatureSetting<Boolean, Token<BRAND>>>())
        } returns false
        every { transactor.callReplicaReadOnly<Map<String, List<Any>>>(any()) } returns mapOf()
        every {
            productOptionPriceConstraints.getMaxRetailPrice(any(), any())
        } returns FaireMoney(amountCents = 1_000_000L)
        every { bulkExportInformationSheetData.getInstructionsSheet(brandToken) } returns instructionsSheet
        every {
            bulkProductsColumnSetGenerator.generateColumnsForExporting(any(), any(), any())
        } returns sampleColumns()
        every {
            bulkProductsColumnSetGenerator.getColumnDefinitionSheetValues(any(), any())
        } returns ColumnDefinitionSheetValues(
            descriptionText = "desc",
            validValuesText = "vv",
            mandatoryOrOptionalText = "Mandatory",
            canDifferAcrossOptionsText = "no",
            exampleText = null,
        )
    }

    private fun sampleColumns(): List<ColumnDefinition<ProductOrOptionData>> {
        // Provide all the columns that getCustomValidations / getDropDownValidations unconditionally
        // look up; otherwise indexOfFirst returns -1 and CellRange(columnStart=-1) throws.
        return listOf(
            statusColumn(0),
            integerColumn(1, ProductColumnIdentifier.CASE_QUANTITY),
            integerColumn(2, ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY),
            fulfillmentBarcodeColumn(FULFILLMENT_BARCODE_COLUMN_INDEX),
            continueSellingOutOfStockColumn(CONTINUE_SELLING_OUT_OF_STOCK_COLUMN_INDEX),
            customLeadTimeColumn(CUSTOM_LEAD_TIME_COLUMN_INDEX),
            integerColumn(CHAR_LIMIT_COLUMN_INDEX, ProductColumnIdentifier.CUSTOM_FIELD_1_CHARACTER_LIMIT),
        )
    }

    private fun faireManagedOnHandColumn(columnIndex: Int): ColumnDefinition<ProductOrOptionData> {
        return ReadOnlyStringColumn(
            columnIndex = columnIndex,
            displayName = ProductColumnIdentifier.FAIRE_MANAGED_ON_HAND.value,
            identifier = ProductColumnIdentifier.FAIRE_MANAGED_ON_HAND,
            writeFunction = { it.faireManagedOnHand?.toString() },
        )
    }

    private fun customLeadTimeColumn(columnIndex: Int): ColumnDefinition<ProductOrOptionData> {
        return EditableStringColumn(
            columnIndex = columnIndex,
            displayName = ProductColumnIdentifier.CUSTOM_LEAD_TIME.value,
            identifier = ProductColumnIdentifier.CUSTOM_LEAD_TIME,
            decorator = { },
            writeFunction = { it.customLeadTimeRange?.name },
            stringTranslator = stringTranslator,
        )
    }

    private fun fulfillmentBarcodeColumn(columnIndex: Int): ColumnDefinition<ProductOrOptionData> {
        return EditableStringColumn(
            columnIndex = columnIndex,
            displayName = ProductColumnIdentifier.FULFILLMENT_BARCODE.value,
            identifier = ProductColumnIdentifier.FULFILLMENT_BARCODE,
            decorator = { this.fulfillmentBarcode = it },
            writeFunction = { it.fulfillmentBarcode },
            stringTranslator = stringTranslator,
        )
    }

    private fun continueSellingOutOfStockColumn(columnIndex: Int): ColumnDefinition<ProductOrOptionData> {
        return EditableBooleanColumn(
            columnIndex = columnIndex,
            displayName = ProductColumnIdentifier.CONTINUE_SELLING_OUT_OF_STOCK.value,
            identifier = ProductColumnIdentifier.CONTINUE_SELLING_OUT_OF_STOCK,
            decorator = { this.continueSellingWhenOutOfStock = it },
            writeFunction = { it.continueSellingWhenOutOfStock },
            trueValueString = bulkUploaderLocalizedStrings.getTrue(),
            falseValueString = bulkUploaderLocalizedStrings.getFalse(),
            stringTranslator = stringTranslator,
        )
    }

    private fun statusColumn(columnIndex: Int): ColumnDefinition<ProductOrOptionData> {
        return EditableConstrainedStringValueColumn(
            columnIndex = columnIndex,
            displayName = "Status",
            identifier = ProductColumnIdentifier.STATUS_V2,
            values = listOf("Active", "Draft"),
            writeFunction = { null },
            stringTranslator = stringTranslator,
        )
    }

    private fun integerColumn(
        columnIndex: Int,
        identifier: ProductColumnIdentifier,
    ): ColumnDefinition<ProductOrOptionData> {
        return EditableIntegerColumn<ProductOrOptionData>(
            columnIndex = columnIndex,
            displayName = identifier.value,
            identifier = identifier,
            decorator = { _ -> },
            writeFunction = { null },
            stringTranslator = stringTranslator,
        )
    }

    private fun buildGenerator(): BulkProductsExportGenerator {
        return BulkProductsExportGenerator(
            bulkProductsColumnSetGenerator = bulkProductsColumnSetGenerator,
            brandCatalogIteratorFactory = brandCatalogIteratorFactory,
            bulkPrepackExporter = bulkPrepackExporter,
            bulkExportInformationSheetData = bulkExportInformationSheetData,
            settings = settings,
            transactor = transactor,
            stringTranslator = stringTranslator,
            bulkUploaderLocalizedStrings = bulkUploaderLocalizedStrings,
            productToProductOrOptionDataConverter = productToProductOrOptionDataConverter,
            productOptionSorter = productOptionSorter,
            catalogProductsBatchSize = 100,
            clock = clock,
            productOptionFulfillmentPreferencesAccessor = productOptionFulfillmentPreferencesAccessor,
        )
    }

    private fun produceSheets(): List<WritableSheet> {
        return buildGenerator().generateWithoutProducts(
            brandToken,
            ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
        )
    }

    private fun produceSheetsForProduct(
        product: Product,
        customLeadTime: CustomLeadTimeBounds? = null,
        faireManagedOnHandQuantitiesByToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity> = mapOf(),
        includesFaireManagedOnHandColumn: Boolean = false,
    ): List<WritableSheet> {
        if (includesFaireManagedOnHandColumn) {
            every {
                bulkProductsColumnSetGenerator.generateColumnsForExporting(any(), any(), any())
            } returns sampleColumns() + faireManagedOnHandColumn(FAIRE_MANAGED_ON_HAND_COLUMN_INDEX)
        }
        val catalogProductInfo = CatalogProductInfo(
            product = product,
            brandManagedOnHandQuantitiesByToken = mapOf(),
            combinedAvailableQuantitiesByToken = mapOf(),
            faireManagedOnHandQuantitiesByToken = faireManagedOnHandQuantitiesByToken,
            customLeadTime = customLeadTime,
        )
        every { brandCatalogIteratorFactory.create(any(), any(), any(), isNull()) } returns mockk {
            every { hasNext() } returnsMany listOf(true, false)
            every { next() } returns listOf(catalogProductInfo)
        }
        every { productOptionSorter.sortedOptionsByVariationMapOrderIfEnabled(product) } returns product.options
        every {
            productToProductOrOptionDataConverter.convertProductWithOptions(
                product = any(),
                option = any(),
                brandManagedOnHandQuantity = any(),
                faireManagedOnHandQuantity = any(),
                fulfillmentBarcode = any(),
                continueSellingWhenOutOfStock = any(),
                customLeadTime = any(),
            )
        } answers {
            ProductOrOptionData(
                faireManagedOnHand = (invocation.args[3] as InventoryQuantity?)?.asNullableLong?.toInt(),
                fulfillmentBarcode = invocation.args[4] as String?,
                continueSellingWhenOutOfStock = invocation.args[5] as Boolean?,
                customLeadTimeRange = (invocation.args[6] as CustomLeadTimeBounds?)?.let { CustomLeadTimeRange.fromBounds(it) },
            )
        }

        return buildGenerator().generate(
            exportFilters = ExportProductFilters(brandToken = brandToken, currentTimeInMillis = 0L),
            sortBy = NAME_ASC,
            brandToken = brandToken,
            columnFilters = ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
        )
    }

    private fun productsSheetDataRow(sheets: List<WritableSheet>): WritableRow {
        val productsSheet = sheets.single { it.name == PRODUCTS_SHEET_NAME }
        return productsSheet.rows[productsSheet.configuration.numHeaderRows]
    }

    @Test
    fun `template contains 4 sheets in expected order`() {
        val sheets = produceSheets()

        assertThat(sheets.map { it.name })
            .containsExactly(INSTRUCTIONS_SHEET_NAME, PRODUCTS_SHEET_NAME, DEFINITIONS_SHEET_NAME, DATA_OPTIONS_SHEET_NAME)
    }

    @Test
    fun `empty template generates zero product rows`() {
        val sheets = produceSheets()
        val productsSheet = sheets.single { it.name == PRODUCTS_SHEET_NAME }

        // Products sheet has header rows but no data rows.
        assertThat(productsSheet.rows.size).isEqualTo(productsSheet.configuration.numHeaderRows)
    }

    @Test
    fun `identifier row in Products sheet is hidden`() {
        val sheets = produceSheets()
        val productsSheet = sheets.single { it.name == PRODUCTS_SHEET_NAME }

        assertThat(productsSheet.configuration.hiddenRowIndices).contains(IDENTIFIER_ROW_INDEX_V1)
    }

    @Test
    fun `Products sheet freezes the first column`() {
        val sheets = produceSheets()
        val productsSheet = sheets.single { it.name == PRODUCTS_SHEET_NAME }

        assertThat(productsSheet.configuration.freezeFirstNColumns).isEqualTo(1)
    }

    @Test
    fun `data options sheet is marked all-cells-read-only`() {
        val sheets = produceSheets()
        val dataOptions = sheets.single { it.name == DATA_OPTIONS_SHEET_NAME }

        assertThat(dataOptions.configuration.makeAllStringCellsReadOnly).isTrue()
    }

    @Test
    fun `instructions sheet is marked all-cells-read-only`() {
        val sheets = produceSheets()
        val instructions = sheets.single { it.name == INSTRUCTIONS_SHEET_NAME }

        assertThat(instructions.configuration.makeAllStringCellsReadOnly).isTrue()
    }

    @Test
    fun `Products sheet validates the customization character limit column as a whole number range`() {
        val productsSheet = produceSheets().single { it.name == PRODUCTS_SHEET_NAME }

        val validation = productsSheet.configuration.validations
            .filterIsInstance<IntegerRangeValidation>()
            .single { it.columnIdentifier == ProductColumnIdentifier.CUSTOM_FIELD_1_CHARACTER_LIMIT }
        with(validation) {
            assertThat(shouldRejectInput).isFalse()
            assertThat(errorTitle).isEqualTo(ProductColumnIdentifier.CUSTOM_FIELD_1_CHARACTER_LIMIT.value)
        }
        with(validation.validatedCellRange) {
            assertThat(sheetName).isEqualTo(PRODUCTS_SHEET_NAME)
            assertThat(rowStart).isEqualTo(productsSheet.configuration.numHeaderRows)
            assertThat(columnStart).isEqualTo(CHAR_LIMIT_COLUMN_INDEX)
            assertThat(columnEnd).isEqualTo(CHAR_LIMIT_COLUMN_INDEX)
        }
    }

    @Test
    fun `exports the fulfillment barcode and the legacy continue-selling flag for the matching option`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val product = Product(
            token = Token.generate<PRODUCT>().id,
            allowSalesWhenOutOfStock = true,
            options = listOf(ProductOption(token = optionToken.id)),
        )
        every {
            productOptionFulfillmentPreferencesAccessor.getFulfillmentPreferencesByOptionToken(listOf(optionToken))
        } returns mapOf(
            optionToken to FulfillmentPreferences(
                fulfillmentBarcodes = listOf("BARCODE123"),
            ),
        )

        val row = productsSheetDataRow(produceSheetsForProduct(product))

        assertThat(row.cells[FULFILLMENT_BARCODE_COLUMN_INDEX].value).isEqualTo("BARCODE123")
        assertThat(row.cells[CONTINUE_SELLING_OUT_OF_STOCK_COLUMN_INDEX].value).isEqualTo(TRUE_VALUE_STRING)
    }

    @Test
    fun `leaves the fulfillment barcode blank and exports the legacy continue-selling flag when no preferences exist`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val product = Product(
            token = Token.generate<PRODUCT>().id,
            allowSalesWhenOutOfStock = true,
            options = listOf(ProductOption(token = optionToken.id)),
        )
        every {
            productOptionFulfillmentPreferencesAccessor.getFulfillmentPreferencesByOptionToken(any())
        } returns mapOf()

        val row = productsSheetDataRow(produceSheetsForProduct(product))

        assertThat(row.cells[FULFILLMENT_BARCODE_COLUMN_INDEX].value).isNull()
        assertThat(row.cells[CONTINUE_SELLING_OUT_OF_STOCK_COLUMN_INDEX].value).isEqualTo(TRUE_VALUE_STRING)
    }

    @Test
    fun `exports the custom lead time loaded with the product`() {
        val product = Product(
            token = Token.generate<PRODUCT>().id,
            options = listOf(ProductOption(token = Token.generate<PRODUCT_OPTION>().id)),
        )

        val row = productsSheetDataRow(
            produceSheetsForProduct(product, CustomLeadTimeBounds(lowerBoundDays = 15, upperBoundDays = 21)),
        )

        assertThat(row.cells[CUSTOM_LEAD_TIME_COLUMN_INDEX].value)
            .isEqualTo(CustomLeadTimeRange.FIFTEEN_TO_TWENTY_ONE_DAYS.name)
    }

    @Test
    fun `leaves the custom lead time blank for a product without an override`() {
        val product = Product(
            token = Token.generate<PRODUCT>().id,
            options = listOf(ProductOption(token = Token.generate<PRODUCT_OPTION>().id)),
        )

        val row = productsSheetDataRow(produceSheetsForProduct(product))

        assertThat(row.cells[CUSTOM_LEAD_TIME_COLUMN_INDEX].value).isNull()
    }

    @Test
    fun `exports the faire managed on-hand of the matching option`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val product = Product(
            token = Token.generate<PRODUCT>().id,
            options = listOf(ProductOption(token = optionToken.id)),
        )

        val row = productsSheetDataRow(
            produceSheetsForProduct(
                product,
                faireManagedOnHandQuantitiesByToken = mapOf(optionToken to InventoryQuantity.Quantity.get(7L)),
                includesFaireManagedOnHandColumn = true,
            ),
        )

        assertThat(row.cells[FAIRE_MANAGED_ON_HAND_COLUMN_INDEX].value).isEqualTo("7")
    }

    @Test
    fun `exports zero faire managed on-hand for an option with no inventory at the FAIRE location`() {
        val product = Product(
            token = Token.generate<PRODUCT>().id,
            options = listOf(ProductOption(token = Token.generate<PRODUCT_OPTION>().id)),
        )

        val row = productsSheetDataRow(
            produceSheetsForProduct(product, includesFaireManagedOnHandColumn = true),
        )

        assertThat(row.cells[FAIRE_MANAGED_ON_HAND_COLUMN_INDEX].value).isEqualTo("0")
    }

    @Test
    fun `leaves the faire managed on-hand blank for an untracked option`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val product = Product(
            token = Token.generate<PRODUCT>().id,
            options = listOf(ProductOption(token = optionToken.id)),
        )

        val row = productsSheetDataRow(
            produceSheetsForProduct(
                product,
                faireManagedOnHandQuantitiesByToken = mapOf(optionToken to InventoryQuantity.Untracked),
                includesFaireManagedOnHandColumn = true,
            ),
        )

        assertThat(row.cells[FAIRE_MANAGED_ON_HAND_COLUMN_INDEX].value).isNull()
    }

    @Test
    fun `does not load the faire managed on-hand when the column is absent`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val product = Product(
            token = Token.generate<PRODUCT>().id,
            options = listOf(ProductOption(token = optionToken.id)),
        )

        produceSheetsForProduct(
            product,
            faireManagedOnHandQuantitiesByToken = mapOf(optionToken to InventoryQuantity.Quantity.get(7L)),
        )

        verify {
            productToProductOrOptionDataConverter.convertProductWithOptions(
                product = any(),
                option = any(),
                brandManagedOnHandQuantity = any(),
                faireManagedOnHandQuantity = isNull(),
                fulfillmentBarcode = any(),
                continueSellingWhenOutOfStock = any(),
                customLeadTime = any(),
            )
        }
    }
}
