package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHELF_LIFE_V2
import com.faire.catalogs.bulk_products.service.BrandBulkProductsColumnSetGenerator
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.ChunkMetadata
import com.faire.catalogs.bulk_products.service.ColumnSetGeneratorProvider
import com.faire.catalogs.bulk_products.service.CustomLeadTimeRange
import com.faire.catalogs.bulk_products.service.CustomizationColumnLabels
import com.faire.catalogs.bulk_products.service.CustomizationFieldType
import com.faire.catalogs.bulk_products.service.CustomizationGroupColumn
import com.faire.catalogs.bulk_products.service.CustomizationGroupField
import com.faire.catalogs.bulk_products.service.FulfilledByFaireOutOfStockPreferencesResolver
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.RowChunk
import com.faire.catalogs.bulk_products.service.SheetParser
import com.faire.catalogs.bulk_products.service.key
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.validators.service.DataConsistencyValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.StringTranslator
import com.faire.persistence.WriteSession
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.BulkProductImportIssue.Code.GROUP_FIELD_INCONSISTENT
import com.faire.proto.data.BulkProductImportIssue.Code.NOTE_DESCRIPTION_UNIFIED
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.settings.Settings
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.EditablePriceColumn
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_NAME = "Linen Tote"
private const val COLOR = "Color"
private const val RED = "Red"
private const val BLUE = "Blue"
private const val GREEN = "Green"
private const val YELLOW = "Yellow"
private const val FIRST_DESCRIPTION = "A roomy linen tote."
private const val SECOND_DESCRIPTION = "A roomy linen tote in green."
private const val DESCRIPTION_UNIFIED_KEY = "xlsx_bulk_uploader.warning.description_unified"
private const val DESCRIPTION_UNIFIED_NOTE = "Used the first row's description"
private const val INCONSISTENT_FIELDS_KEY = "xlsx_bulk_uploader.error.inconsistent_product_fields"
private const val INCONSISTENT_STATUS_ERROR = "All rows for a product must have the same Status"
private const val STATUS_HEADER_KEY = "xlsx_bulk_uploader.product_status_header"
private const val STATUS_HEADER = "Status"
private const val DESCRIPTION_HEADER_KEY = "xlsx_bulk_uploader.description_header"
private const val DESCRIPTION_HEADER = "Description"
private const val INCONSISTENT_DESCRIPTION_ERROR = "All rows for a product must have the same Description"
private const val CUSTOMIZATION_CHARGE_HEADER_CURRENCY_KEY = "xlsx_bulk_uploader.customization_charge_header_currency"
private const val CUSTOM_LEAD_TIME_HEADER_KEY = "xlsx_bulk_uploader.custom_lead_time_header"
private const val CUSTOM_LEAD_TIME_HEADER = "Custom Lead Time"
private const val CONTINUE_SELLING_FBF_HEADER_KEY = "xlsx_bulk_uploader.continue_selling_header_fulfilled_by_faire"
private const val CONTINUE_SELLING_FBF_HEADER = "Continue selling and fulfill yourself"
private const val SHELF_LIFE_HEADER = "Shelf life"
private const val UP_TO_TWO_WEEKS = "Up to 2 weeks"
private const val ONE_YEAR_OR_MORE = "1 year or more"
private const val ENGRAVING = "Engraving"
private const val LOGO = "Logo"
private const val CUSTOMIZATION_NAME_LABEL = "Name"
private const val CUSTOMIZATION_TYPE_LABEL = "Type"
private const val CUSTOMIZATION_OPTIONS_LABEL = "Options"
private const val CUSTOMIZATION_CHAR_LIMIT_LABEL = "Char Limit"
private const val FIRST_GROUP_INDEX = 0
private const val SECOND_GROUP_NUMBER = 2
private const val SECOND_GROUP_INDEX = SECOND_GROUP_NUMBER - 1
private const val FIFTH_GROUP_NUMBER = 5
private const val FIFTH_GROUP_INDEX = FIFTH_GROUP_NUMBER - 1
private const val SHORT_CHAR_LIMIT = 10
private const val LONG_CHAR_LIMIT = 20
private val GROUP_HEADER_LABELS_BY_FIELD = mapOf(
    CustomizationGroupField.NAME to CUSTOMIZATION_NAME_LABEL,
    CustomizationGroupField.TYPE to CUSTOMIZATION_TYPE_LABEL,
    CustomizationGroupField.OPTIONS to CUSTOMIZATION_OPTIONS_LABEL,
    CustomizationGroupField.CHAR_LIMIT to CUSTOMIZATION_CHAR_LIMIT_LABEL,
)
private val FIVE_CAD = moneyOf(5_00L, CurrencyUnit.CAD)
private val TEN_CAD = moneyOf(10_00L, CurrencyUnit.CAD)
private val FIVE_GBP = moneyOf(5_00L, CurrencyUnit.GBP)
private val TEN_GBP = moneyOf(10_00L, CurrencyUnit.GBP)
private val FIVE_EUR = moneyOf(5_00L, CurrencyUnit.EUR)
private val TEN_EUR = moneyOf(10_00L, CurrencyUnit.EUR)
private val FIVE_AUD = moneyOf(5_00L, CurrencyUnit.AUD)
private val TEN_AUD = moneyOf(10_00L, CurrencyUnit.AUD)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class DataConsistencyValidatorTest {
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val productVariationOptionNamesProvider = mockk<ProductVariationOptionNamesProvider>(relaxed = true)
    private val columnSetGenerator = mockk<BrandBulkProductsColumnSetGenerator>(relaxed = true)
    private val columnSetGeneratorProvider = mockk<ColumnSetGeneratorProvider>()
    private val importLogger = mockk<ImportLogger>(relaxed = true)
    private val brandToken = "b_test".toToken<BRAND>()

    private val settings = mockk<Settings>()
    private val customizationColumnLabels = mockk<CustomizationColumnLabels>()
    private val fulfilledByFaireOutOfStockPreferencesResolver = mockk<FulfilledByFaireOutOfStockPreferencesResolver>()

    private val validator = DataConsistencyValidator(
        stringTranslator = stringTranslator,
        productVariationOptionNamesProvider = productVariationOptionNamesProvider,
        columnSetGeneratorProvider = columnSetGeneratorProvider,
        settings = settings,
        customizationColumnLabels = customizationColumnLabels,
        fulfilledByFaireOutOfStockPreferencesResolver = fulfilledByFaireOutOfStockPreferencesResolver,
    )

    @BeforeEach
    fun setUp() {
        every { fulfilledByFaireOutOfStockPreferencesResolver.isFulfilledByFaireBrand(any()) } returns false
        every { columnSetGeneratorProvider.get(any()) } returns columnSetGenerator
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns false
        every { customizationColumnLabels.header(any(), any()) } answers {
            val column = CustomizationGroupColumn(groupIndex = firstArg(), field = secondArg())
            groupHeader(column.groupNumber, GROUP_HEADER_LABELS_BY_FIELD.getValue(column.field))
        }
    }

    @Test
    fun `validateChunk skips an attribute that differs across rows when it has no column definition`() {
        every {
            columnSetGenerator.getColumnDefinitionForColumnIdentifier(
                identifier = SHELF_LIFE_V2,
                columnIndex = -1,
                exportColumnFilters = null,
            )
        } returns null
        val rows = optionRows(
            firstRow = { attributes[SHELF_LIFE_V2] = shelfLifeValue(UP_TO_TWO_WEEKS) },
            secondRow = { attributes[SHELF_LIFE_V2] = shelfLifeValue(ONE_YEAR_OR_MORE) },
        )

        assertThat(validate(rows, importLogger)).isTrue()
    }

    @Test
    fun `validateChunk does not look up the column for an attribute that matches across rows`() {
        val rows = optionRows(
            firstRow = { attributes[SHELF_LIFE_V2] = shelfLifeValue(ONE_YEAR_OR_MORE) },
            secondRow = { attributes[SHELF_LIFE_V2] = shelfLifeValue(ONE_YEAR_OR_MORE) },
        )

        assertThat(validate(rows, importLogger)).isTrue()
        verify(exactly = 0) { columnSetGenerator.getColumnDefinitionForColumnIdentifier(any(), any(), any()) }
    }

    @Test
    fun `validateChunk fails and logs an error when rows for the same product have different statuses`() {
        val rows = listOf(
            ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED),
            ProductOrOptionData(status = ProductOrOptionStatus.DELETED),
        ).mapIndexed { index, data ->
            ProductOrOptionDataRow(rowNumber = index, productOrOptionData = data, rowGroupHasErrors = false)
        }

        val recordingLogger = RecordingImportLogger()

        val result = validator.validateChunk(
            brandToken = brandToken,
            importType = BULK_UPLOADER,
            productOrOptionDataRows = rows,
            logger = recordingLogger,
        )

        assertThat(result).isFalse()
        assertThat(recordingLogger.rowErrors).hasSize(1)
        assertThat(recordingLogger.rowErrors.single().first).isEqualTo(rows)
    }

    @Test
    fun `validateChunk succeeds when rows for the same product share the same status`() {
        val rows = listOf(
            ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED),
            ProductOrOptionData(status = ProductOrOptionStatus.PUBLISHED),
        ).mapIndexed { index, data ->
            ProductOrOptionDataRow(rowNumber = index, productOrOptionData = data, rowGroupHasErrors = false)
        }

        val result = validator.validateChunk(
            brandToken = brandToken,
            importType = BULK_UPLOADER,
            productOrOptionDataRows = rows,
            logger = importLogger,
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `validateChunk requires continue selling to match across options`() {
        val result = validator.validateChunk(
            brandToken = brandToken,
            importType = BULK_UPLOADER,
            productOrOptionDataRows = listOf(
                productOrOptionDataRow(rowNumber = 1, continueSellingWhenOutOfStock = true),
                productOrOptionDataRow(rowNumber = 2, continueSellingWhenOutOfStock = false),
            ),
            logger = importLogger,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `validateChunk names the continue selling column with the brand's header copy`() {
        every { fulfilledByFaireOutOfStockPreferencesResolver.isFulfilledByFaireBrand(brandToken) } returns true
        every { stringTranslator.get(CONTINUE_SELLING_FBF_HEADER_KEY) } returns CONTINUE_SELLING_FBF_HEADER
        val inconsistentColumns = mutableListOf<String>()
        every { stringTranslator.concatenateListWithAnd(any()) } answers {
            val columns = firstArg<List<String>>()
            inconsistentColumns += columns
            columns.joinToString()
        }

        val result = validator.validateChunk(
            brandToken = brandToken,
            importType = BULK_UPLOADER,
            productOrOptionDataRows = listOf(
                productOrOptionDataRow(rowNumber = 1, continueSellingWhenOutOfStock = true),
                productOrOptionDataRow(rowNumber = 2, continueSellingWhenOutOfStock = false),
            ),
            logger = importLogger,
        )

        assertThat(result).isFalse()
        assertThat(inconsistentColumns).containsExactly(CONTINUE_SELLING_FBF_HEADER)
    }

    @Test
    fun `validateChunk uses the first row's description for variants with different descriptions`() {
        enableCoreImprovements()
        every { stringTranslator.get(DESCRIPTION_UNIFIED_KEY) } returns DESCRIPTION_UNIFIED_NOTE
        val rows = descriptionRows(
            listOf(FIRST_DESCRIPTION, FIRST_DESCRIPTION, SECOND_DESCRIPTION, null),
            optionValues = listOf(RED, BLUE, GREEN, YELLOW),
        )
        val recordingLogger = RecordingImportLogger()

        val result = validate(rows, recordingLogger)

        assertThat(result).isTrue()
        assertThat(descriptionsOf(rows)).containsOnly(FIRST_DESCRIPTION)
        assertThat(rows.map { it.productOrOptionData.status }).containsOnly(ProductOrOptionStatus.PUBLISHED)
        assertThat(recordingLogger.rowErrors).isEmpty()
        assertThat(recordingLogger.rowWarnings.map { (row, _) -> row }).containsExactly(rows[2], rows[3])
        assertThat(recordingLogger.rowWarnings.map { (_, warning) -> warning }.distinct()).containsExactly(
            BulkImportError(
                englishMessage = "",
                localizedMessage = DESCRIPTION_UNIFIED_NOTE,
                key = DESCRIPTION_UNIFIED_KEY,
                code = NOTE_DESCRIPTION_UNIFIED,
                columnIdentifier = PRODUCT_DESCRIPTION.name,
            ),
        )
    }

    @Test
    fun `validateChunk fails with a duplicate name error for option-less rows with different descriptions`() {
        enableCoreImprovements()
        val rows = descriptionRows(listOf(FIRST_DESCRIPTION, SECOND_DESCRIPTION), optionValues = listOf(null, null))
        val recordingLogger = RecordingImportLogger()

        val result = validate(rows, recordingLogger)

        assertThat(result).isFalse()
        assertThat(descriptionsOf(rows)).containsExactly(FIRST_DESCRIPTION, SECOND_DESCRIPTION)
        assertThat(recordingLogger.rowWarnings).isEmpty()
        with(recordingLogger.rowErrors.single()) {
            assertThat(first).isEqualTo(rows)
            assertThat(second.key).isEqualTo("xlsx_bulk_uploader.error.product_name_used_twice")
            assertThat(second.code).isEqualTo(GROUP_FIELD_INCONSISTENT)
        }
    }

    @Test
    fun `validateChunk leaves description out of the inconsistent fields when variants also differ in another field`() {
        enableCoreImprovements()
        every { stringTranslator.get(STATUS_HEADER_KEY) } returns STATUS_HEADER
        every { stringTranslator.concatenateListWithAnd(any()) } answers { firstArg<List<String>>().joinToString() }
        every { stringTranslator.get(INCONSISTENT_FIELDS_KEY, STATUS_HEADER) } returns INCONSISTENT_STATUS_ERROR
        val rows = descriptionRows(listOf(FIRST_DESCRIPTION, SECOND_DESCRIPTION), optionValues = listOf(RED, BLUE))
        rows.last().productOrOptionData.status = ProductOrOptionStatus.DRAFT
        val recordingLogger = RecordingImportLogger()

        val result = validate(rows, recordingLogger)

        assertThat(result).isFalse()
        assertThat(recordingLogger.rowWarnings).isEmpty()
        with(recordingLogger.rowErrors.single().second) {
            assertThat(key).isEqualTo(INCONSISTENT_FIELDS_KEY)
            assertThat(localizedMessage).isEqualTo(INCONSISTENT_STATUS_ERROR)
        }
    }

    @Test
    fun `validateChunk fails variants with different descriptions when core improvements are disabled`() {
        val rows = descriptionRows(listOf(FIRST_DESCRIPTION, SECOND_DESCRIPTION), optionValues = listOf(RED, BLUE))
        val recordingLogger = RecordingImportLogger()

        val result = validate(rows, recordingLogger)

        assertThat(result).isFalse()
        assertThat(descriptionsOf(rows)).containsExactly(FIRST_DESCRIPTION, SECOND_DESCRIPTION)
        assertThat(recordingLogger.rowWarnings).isEmpty()
        assertThat(recordingLogger.rowErrors.single().second.key).isEqualTo(INCONSISTENT_FIELDS_KEY)
    }

    @Test
    fun `validateChunk names description as inconsistent for option-less rows when core improvements are disabled`() {
        every { stringTranslator.get(DESCRIPTION_HEADER_KEY) } returns DESCRIPTION_HEADER
        every { stringTranslator.concatenateListWithAnd(any()) } answers { firstArg<List<String>>().joinToString() }
        every {
            stringTranslator.get(INCONSISTENT_FIELDS_KEY, DESCRIPTION_HEADER)
        } returns INCONSISTENT_DESCRIPTION_ERROR
        val rows = descriptionRows(listOf(FIRST_DESCRIPTION, SECOND_DESCRIPTION), optionValues = listOf(null, null))
        val recordingLogger = RecordingImportLogger()

        val result = validate(rows, recordingLogger)

        assertThat(result).isFalse()
        assertThat(recordingLogger.rowWarnings).isEmpty()
        with(recordingLogger.rowErrors.single().second) {
            assertThat(key).isEqualTo(INCONSISTENT_FIELDS_KEY)
            assertThat(localizedMessage).isEqualTo(INCONSISTENT_DESCRIPTION_ERROR)
        }
    }

    @Test
    fun `validateChunk rejects option rows with different Canadian customization charges`() {
        assertRejectsInconsistentColumns(
            listOf(chargeHeader(CurrencyUnit.CAD)),
            firstRow = { canadianCustomizationCharge = FIVE_CAD },
            secondRow = { canadianCustomizationCharge = TEN_CAD },
        )
    }

    @Test
    fun `validateChunk rejects option rows with different UK customization charges`() {
        assertRejectsInconsistentColumns(
            listOf(chargeHeader(CurrencyUnit.GBP)),
            firstRow = { ukCustomizationCharge = FIVE_GBP },
            secondRow = { ukCustomizationCharge = TEN_GBP },
        )
    }

    @Test
    fun `validateChunk rejects option rows with different EU customization charges`() {
        assertRejectsInconsistentColumns(
            listOf(chargeHeader(CurrencyUnit.EUR)),
            firstRow = { euCustomizationCharge = FIVE_EUR },
            secondRow = { euCustomizationCharge = TEN_EUR },
        )
    }

    @Test
    fun `validateChunk rejects option rows with different Australian customization charges`() {
        assertRejectsInconsistentColumns(
            listOf(chargeHeader(CurrencyUnit.AUD)),
            firstRow = { australianCustomizationCharge = FIVE_AUD },
            secondRow = { australianCustomizationCharge = TEN_AUD },
        )
    }

    @Test
    fun `validateChunk rejects a non-USD customization charge left blank on a later option row`() {
        assertRejectsInconsistentColumns(
            listOf(chargeHeader(CurrencyUnit.CAD)),
            firstRow = { canadianCustomizationCharge = FIVE_CAD },
            secondRow = { canadianCustomizationCharge = EditablePriceColumn.BLANK },
        )
    }

    @Test
    fun `validateChunk rejects option rows with different custom lead times`() {
        assertRejectsInconsistentColumns(
            listOf(CUSTOM_LEAD_TIME_HEADER),
            firstRow = { customLeadTimeRange = CustomLeadTimeRange.ONE_TO_THREE_DAYS },
            secondRow = { customLeadTimeRange = CustomLeadTimeRange.NINETY_PLUS_DAYS },
        )
    }

    @Test
    fun `validateChunk rejects a custom lead time left blank on a later option row`() {
        assertRejectsInconsistentColumns(
            listOf(CUSTOM_LEAD_TIME_HEADER),
            firstRow = { customLeadTimeRange = CustomLeadTimeRange.ONE_TO_THREE_DAYS },
            secondRow = { customLeadTimeRange = null },
        )
    }

    @Test
    fun `validateChunk names the attribute column when only an attribute differs across option rows`() {
        val shelfLifeColumn = mockk<ColumnDefinition<ProductOrOptionData>> {
            every { displayName } returns SHELF_LIFE_HEADER
        }
        every {
            columnSetGenerator.getColumnDefinitionForColumnIdentifier(
                identifier = SHELF_LIFE_V2,
                columnIndex = -1,
                exportColumnFilters = null,
            )
        } returns shelfLifeColumn

        assertRejectsInconsistentColumns(
            listOf(SHELF_LIFE_HEADER),
            firstRow = { attributes[SHELF_LIFE_V2] = shelfLifeValue(UP_TO_TWO_WEEKS) },
            secondRow = { attributes[SHELF_LIFE_V2] = shelfLifeValue(ONE_YEAR_OR_MORE) },
        )
    }

    @Test
    fun `validateChunk rejects option rows with different customization names`() {
        assertRejectsInconsistentColumns(
            listOf(groupHeader(SECOND_GROUP_NUMBER, CUSTOMIZATION_NAME_LABEL)),
            firstRow = { updateCustomizationGroup(SECOND_GROUP_INDEX) { copy(name = ENGRAVING) } },
            secondRow = { updateCustomizationGroup(SECOND_GROUP_INDEX) { copy(name = LOGO) } },
        )
    }

    @Test
    fun `validateChunk rejects option rows with different customization types`() {
        assertRejectsInconsistentColumns(
            listOf(groupHeader(SECOND_GROUP_NUMBER, CUSTOMIZATION_TYPE_LABEL)),
            firstRow = {
                updateCustomizationGroup(SECOND_GROUP_INDEX) { copy(type = CustomizationFieldType.TEXT) }
            },
            secondRow = {
                updateCustomizationGroup(SECOND_GROUP_INDEX) { copy(type = CustomizationFieldType.DROPDOWN) }
            },
        )
    }

    @Test
    fun `validateChunk rejects option rows with different customization options`() {
        assertRejectsInconsistentColumns(
            listOf(groupHeader(SECOND_GROUP_NUMBER, CUSTOMIZATION_OPTIONS_LABEL)),
            firstRow = { updateCustomizationGroup(SECOND_GROUP_INDEX) { copy(options = listOf(RED, BLUE)) } },
            secondRow = { updateCustomizationGroup(SECOND_GROUP_INDEX) { copy(options = listOf(BLUE, RED)) } },
        )
    }

    @Test
    fun `validateChunk rejects option rows with different customization char limits`() {
        assertRejectsInconsistentColumns(
            listOf(groupHeader(SECOND_GROUP_NUMBER, CUSTOMIZATION_CHAR_LIMIT_LABEL)),
            firstRow = { applyCustomizationGroupCharLimit(SECOND_GROUP_INDEX, SHORT_CHAR_LIMIT) },
            secondRow = { applyCustomizationGroupCharLimit(SECOND_GROUP_INDEX, LONG_CHAR_LIMIT) },
        )
    }

    @Test
    fun `validateChunk rejects a customization group left blank on a later option row`() {
        assertRejectsInconsistentColumns(
            listOf(
                groupHeader(FIFTH_GROUP_NUMBER, CUSTOMIZATION_TYPE_LABEL),
                groupHeader(FIFTH_GROUP_NUMBER, CUSTOMIZATION_NAME_LABEL),
                groupHeader(FIFTH_GROUP_NUMBER, CUSTOMIZATION_OPTIONS_LABEL),
            ),
            firstRow = {
                updateCustomizationGroup(FIFTH_GROUP_INDEX) {
                    copy(name = ENGRAVING, type = CustomizationFieldType.DROPDOWN, options = listOf(RED, BLUE))
                }
            },
            secondRow = {},
        )
    }

    @Test
    fun `validateChunk accepts option rows whose customization columns match`() {
        val fillCustomizationColumns: ProductOrOptionData.() -> Unit = {
            canadianCustomizationCharge = FIVE_CAD
            ukCustomizationCharge = FIVE_GBP
            euCustomizationCharge = FIVE_EUR
            australianCustomizationCharge = FIVE_AUD
            customLeadTimeRange = CustomLeadTimeRange.ONE_TO_THREE_DAYS
            updateCustomizationGroup(FIRST_GROUP_INDEX) {
                copy(name = ENGRAVING, type = CustomizationFieldType.TEXT, charLimit = SHORT_CHAR_LIMIT)
            }
            updateCustomizationGroup(SECOND_GROUP_INDEX) {
                copy(name = LOGO, type = CustomizationFieldType.DROPDOWN, options = listOf(RED, BLUE))
            }
        }
        val rows = optionRows(firstRow = fillCustomizationColumns, secondRow = fillCustomizationColumns)
        val recordingLogger = RecordingImportLogger()

        val result = validate(rows, recordingLogger)

        assertThat(result).isTrue()
        assertThat(recordingLogger.rowErrors).isEmpty()
    }

    private fun assertRejectsInconsistentColumns(
        expectedColumns: List<String>,
        firstRow: ProductOrOptionData.() -> Unit,
        secondRow: ProductOrOptionData.() -> Unit,
    ) {
        stubCustomizationHeaders()
        val inconsistentColumns = mutableListOf<String>()
        every { stringTranslator.concatenateListWithAnd(any()) } answers {
            val columns = firstArg<List<String>>()
            inconsistentColumns += columns
            columns.joinToString()
        }
        val rows = optionRows(firstRow, secondRow)
        val recordingLogger = RecordingImportLogger()

        val result = validate(rows, recordingLogger)

        assertThat(result).isFalse()
        assertThat(inconsistentColumns).containsExactlyElementsOf(expectedColumns)
        with(recordingLogger.rowErrors.single()) {
            assertThat(first).isEqualTo(rows)
            assertThat(second.key).isEqualTo(INCONSISTENT_FIELDS_KEY)
        }
    }

    private fun stubCustomizationHeaders() {
        for (currency in listOf(CurrencyUnit.CAD, CurrencyUnit.GBP, CurrencyUnit.EUR, CurrencyUnit.AUD)) {
            every {
                stringTranslator.get(CUSTOMIZATION_CHARGE_HEADER_CURRENCY_KEY, currency.code)
            } returns chargeHeader(currency)
        }
        every { stringTranslator.get(CUSTOM_LEAD_TIME_HEADER_KEY) } returns CUSTOM_LEAD_TIME_HEADER
    }

    private fun chargeHeader(currency: CurrencyUnit): String = "Customization Charge Per Unit (${currency.code})"

    private fun groupHeader(groupNumber: Int, fieldLabel: String): String = "Customization $groupNumber $fieldLabel"

    private fun shelfLifeValue(value: String): ProductTaxonomyAttributeValues =
        ProductTaxonomyAttributeValues(values = listOf(ProductTaxonomyAttributeValue(value_ = value)))

    private fun optionRows(
        firstRow: ProductOrOptionData.() -> Unit,
        secondRow: ProductOrOptionData.() -> Unit,
    ): List<ProductOrOptionDataRow> {
        return listOf(RED to firstRow, BLUE to secondRow).mapIndexed { index, (optionValue, decorate) ->
            ProductOrOptionDataRow(
                rowNumber = index,
                productOrOptionData = ProductOrOptionData(
                    name = PRODUCT_NAME,
                    status = ProductOrOptionStatus.PUBLISHED,
                    option1Name = COLOR,
                    option1Value = optionValue,
                ).apply(decorate),
                rowGroupHasErrors = false,
            )
        }
    }

    private fun enableCoreImprovements() {
        every { settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns true
    }

    private fun validate(rows: List<ProductOrOptionDataRow>, logger: ImportLogger): Boolean {
        return validator.validateChunk(
            brandToken = brandToken,
            importType = BULK_UPLOADER,
            productOrOptionDataRows = rows,
            logger = logger,
        )
    }

    private fun descriptionsOf(rows: List<ProductOrOptionDataRow>): List<String?> =
        rows.map { it.productOrOptionData.description }

    private fun descriptionRows(
        descriptions: List<String?>,
        optionValues: List<String?>,
    ): List<ProductOrOptionDataRow> {
        return descriptions.zip(optionValues).mapIndexed { index, (description, optionValue) ->
            ProductOrOptionDataRow(
                rowNumber = index,
                productOrOptionData = ProductOrOptionData(
                    name = PRODUCT_NAME,
                    status = ProductOrOptionStatus.PUBLISHED,
                    description = description,
                    option1Name = optionValue?.let { COLOR },
                    option1Value = optionValue,
                ),
                rowGroupHasErrors = false,
            )
        }
    }

    private fun productOrOptionDataRow(
        rowNumber: Int,
        continueSellingWhenOutOfStock: Boolean?,
    ): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(
            rowNumber = rowNumber,
            productOrOptionData = ProductOrOptionData(
                continueSellingWhenOutOfStock = continueSellingWhenOutOfStock,
            ),
            rowGroupHasErrors = false,
        )
    }
}

private class RecordingImportLogger : ImportLogger {
    val rowErrors = mutableListOf<Pair<List<ProductOrOptionDataRow>, BulkImportError>>()
    val rowWarnings = mutableListOf<Pair<ProductOrOptionDataRow, BulkImportError>>()

    override fun logChunkErrors(chunkMetadata: ChunkMetadata, error: BulkImportError): Unit = Unit

    override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, error: BulkImportError) {
        rowErrors += productOrOptionDataRows to error
    }

    override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, throwable: Throwable): Unit = Unit

    override fun logRowError(
        row: ProductOrOptionDataRow,
        error: BulkImportError,
        productToken: Token<PRODUCT>?,
    ): Unit = Unit

    override fun logRowColumnErrors(
        rowNumber: Int,
        rowKey: String?,
        columnErrors: List<SheetParser.ColumnError>,
    ): Unit = Unit

    override fun logRowChunkError(rowChunk: RowChunk<*, *>, error: BulkImportError): Unit = Unit

    override fun logRowWarning(row: ProductOrOptionDataRow, warning: BulkImportError) {
        rowWarnings += row to warning
    }

    override fun logDryRunRowNotes(productOrOptionDataRows: List<ProductOrOptionDataRow>): Unit = Unit

    override fun logProductUnchanged(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ): Unit = Unit

    override fun logProductCreated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        isDraft: Boolean,
        draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    ): Unit = Unit

    override fun logProductUpdated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ): Unit = Unit

    override fun logProductDeleted(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
    ): Unit = Unit

    override fun logRowSuccess(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        action: BulkProductImportRunLog.EntityAction,
        draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    ): Unit = Unit

    override fun logFileError(error: BulkImportError): Unit = Unit

    override fun logRowQualityIssue(
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        message: String,
    ): Unit = Unit
}
