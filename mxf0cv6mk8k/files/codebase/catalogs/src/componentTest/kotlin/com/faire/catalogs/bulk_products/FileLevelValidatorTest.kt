package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_MAX_BLANK_PRODUCT_NAME_ROWS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STYLE_CODE
import com.faire.catalogs.bulk_products.n41.n41LinesheetMapperConfig
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.IDENTIFIER_ROW_INDEX
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.NUM_HEADERS
import com.faire.catalogs.bulk_products.service.ColumnSetGeneratorProvider
import com.faire.catalogs.bulk_products.service.FileLevelValidator
import com.faire.catalogs.bulk_products.service.FileLevelValidator.ValidateResult
import com.faire.catalogs.bulk_products.service.ImportResultColumnIdentifier
import com.faire.catalogs.bulk_products.service.KeyColumnProvider
import com.faire.catalogs.bulk_products.service.key
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.test.FaireTestRule
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Rule
import org.junit.Test

private const val NO_PRODUCTS_IN_FILE_MESSAGE =
    "We couldn’t find any products in this file. Add your products to the Products tab of the Faire template, " +
        "then upload again."
private const val OPEN_SIZING = "Open Sizing"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class FileLevelValidatorTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            DefaultSettingsModule(),
            SeededLocaleKeyModule,
            TestStringTranslatorModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<ColumnSetGeneratorProvider>().toInstance(BulkImportSheetTestSupport.columnSetGeneratorProvider())
                    bind<KeyColumnProvider>().toInstance(BulkImportSheetTestSupport.keyColumnProvider())
                }
            },
        )
        .build()

    @Inject
    private lateinit var fileLevelValidator: FileLevelValidator

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `sheet with identified columns and a product row passes`() {
        val identifierRow = identifierRow(listOf(PRODUCT_NAME.value, PRODUCT_DESCRIPTION.value))
        val sheet = sheetWithIdentifierRow(
            identifierRow = identifierRow,
            productRows = listOf(productRow(listOf("Valid Product", "A description"))),
        )

        val result = fileLevelValidator.validate(BULK_UPLOADER, sheet, identifierRow)

        assertThat(result).isInstanceOf(ValidateResult.Success::class.java)
    }

    @Test
    fun `style code column is identified`() {
        val identifierRow = identifierRow(listOf(PRODUCT_NAME.value, PRODUCT_DESCRIPTION.value, STYLE_CODE.value))
        val sheet = sheetWithIdentifierRow(
            identifierRow = identifierRow,
            productRows = listOf(productRow(listOf("Valid Product", "A description", "ST-1042"))),
        )

        val result = fileLevelValidator.validate(BULK_UPLOADER, sheet, identifierRow)

        assertThat(result).isInstanceOf(ValidateResult.Success::class.java)
    }

    @Test
    fun `the style code column of a mapped N41 sheet adds no unidentified column`() {
        val mappedColumns = n41LinesheetMapperConfig(
            stringTranslator = stringTranslator,
            locale = LocaleKey.ENGLISH,
            currency = CurrencyUnit.USD,
            productNameColumn = PRODUCT_NAME_ENGLISH.value,
            sheetName = "Products",
        ).target.columns.map { it.name }

        val withStyleCode = validateHeader(mappedColumns)
        val withoutStyleCode = validateHeader(mappedColumns - STYLE_CODE.value)

        assertThat(mappedColumns).contains(STYLE_CODE.value)
        assertThat(errorMessageOf(withStyleCode)).isEqualTo(errorMessageOf(withoutStyleCode))
    }

    @Test
    fun `unidentified columns return file-level error`() {
        val identifierRow = identifierRow(listOf(PRODUCT_NAME.value, PRODUCT_DESCRIPTION.value, "BOGUS_COLUMN"))
        val sheet = sheetWithIdentifierRow(
            identifierRow = identifierRow,
            productRows = listOf(productRow(listOf("Valid Product", "A description", "Bogus"))),
        )

        val result = fileLevelValidator.validate(BULK_UPLOADER, sheet, identifierRow)

        assertErrorMessage(
            result,
            "We don’t recognize these columns: C. Delete any columns you added to the template, then upload again.",
        )
    }

    @Test
    fun `missing key column returns file-level error`() {
        val identifierRow = identifierRow(listOf(PRODUCT_DESCRIPTION.value))
        val sheet = sheetWithIdentifierRow(
            identifierRow = identifierRow,
            productRows = listOf(productRow(listOf("A description"))),
        )

        val result = fileLevelValidator.validate(BULK_UPLOADER, sheet, identifierRow)

        assertErrorMessage(
            result,
            "Your file is missing a required column: Product Name (English). " +
                "Download a new template, copy your products into it, and upload again.",
        )
    }

    @Test
    fun `sheet with no valid product rows returns file-level error`() {
        val identifierRow = identifierRow(listOf(PRODUCT_NAME.value, PRODUCT_DESCRIPTION.value))
        val sheet = sheetWithIdentifierRow(
            identifierRow = identifierRow,
            productRows = listOf(productRow(listOf("", ""))),
        )

        val result = fileLevelValidator.validate(BULK_UPLOADER, sheet, identifierRow)

        assertErrorMessage(result, NO_PRODUCTS_IN_FILE_MESSAGE)
    }

    @Test
    fun `sheet with only a displaced instruction row returns the empty-file error`() {
        val identifierRow = identifierRow(
            listOf(PRODUCT_NAME.value, PRODUCT_DESCRIPTION.value, ImportResultColumnIdentifier.RESULT.value),
        )
        val sheet = sheetWithIdentifierRow(
            identifierRow = identifierRow,
            productRows = listOf(productRow(listOf("Mandatory", "Optional", "Previous import result"))),
        )

        val result = fileLevelValidator.validate(BULK_UPLOADER, sheet, identifierRow)

        assertThat(result).isInstanceOfSatisfying(ValidateResult.Error::class.java) { failure ->
            assertThat(failure.error.key).isEqualTo("xlsx_bulk_uploader.error.no_valid_product_rows")
        }
    }

    @Test
    fun `instruction row between products does not count toward the blank name limit`() {
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_MAX_BLANK_PRODUCT_NAME_ROWS, 1)
        val identifierRow = identifierRow(listOf(PRODUCT_NAME.value, PRODUCT_DESCRIPTION.value, STYLE_CODE.value))
        val sheet = sheetWithIdentifierRow(
            identifierRow = identifierRow,
            productRows = productRows(
                listOf(
                    listOf("Cotton Crew Tee"),
                    listOf("", "A product description"),
                    listOf("", "Optional", "Optional"),
                    listOf("Wool Sweater"),
                ),
            ),
        )

        val result = fileLevelValidator.validate(BULK_UPLOADER, sheet, identifierRow)

        assertThat(result).isInstanceOfSatisfying(ValidateResult.Success::class.java) { success ->
            with(success) {
                assertThat(warning).isNull()
                assertThat(productSheet.rows).containsExactlyElementsOf(sheet.rows)
            }
        }
    }

    @Test
    fun `files are truncated at a large chunk of rows with missing product names`() {
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_MAX_BLANK_PRODUCT_NAME_ROWS, 20)
        val identifierRow = identifierRow(listOf(PRODUCT_NAME.value, PRODUCT_DESCRIPTION.value))
        val rows = productRows(
            List(2) { listOf("", OPEN_SIZING) } +
                List(2) { listOf<String>() } +
                listOf(listOf("Product 1", "")) +
                List(21) { listOf("", OPEN_SIZING) } +
                listOf(listOf("Product 2", "")),
        )
        val firstTruncatedRowNumber = rows[5].rowNumber
        val sheet = sheetWithIdentifierRow(identifierRow, rows)

        val result = fileLevelValidator.validate(BULK_UPLOADER, sheet, identifierRow)

        assertThat(result).isInstanceOfSatisfying(ValidateResult.Success::class.java) { success ->
            assertThat(success.productSheet.rows.last().rowNumber).isEqualTo(rows[4].rowNumber)
        }
        assertTruncationWarning(result, firstTruncatedRowNumber, maxBlankRows = 20)
    }

    @Test
    fun `files that are empty after truncation get a file-level error`() {
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_MAX_BLANK_PRODUCT_NAME_ROWS, 20)
        val identifierRow = identifierRow(listOf(PRODUCT_NAME.value, PRODUCT_DESCRIPTION.value))
        val rows = productRows(
            List(2) { listOf<String>() } + List(21) { listOf("", OPEN_SIZING) } + listOf(listOf("Product 2", "")),
        )
        val sheet = sheetWithIdentifierRow(identifierRow, rows)

        val result = fileLevelValidator.validate(BULK_UPLOADER, sheet, identifierRow)

        assertErrorMessage(result, NO_PRODUCTS_IN_FILE_MESSAGE)
        assertTruncationWarning(result, rows[2].rowNumber, maxBlankRows = 20)
    }

    @Test
    fun `files with rows missing product name cells are invalid`() {
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_MAX_BLANK_PRODUCT_NAME_ROWS, 1)
        val identifierRow = identifierRow(listOf(PRODUCT_NAME.value, PRODUCT_DESCRIPTION.value))
        val blankNameRow = productRow(listOf("", "Product 1 description"))
        val missingNameCellRow = UnvalidatedRow(
            rowNumber = NUM_HEADERS + 2,
            cells = listOf(UnvalidatedCell(columnIndex = 1, type = CellType.String, value = "Product 2 description")),
        )

        val result = fileLevelValidator.validate(
            BULK_UPLOADER,
            sheetWithIdentifierRow(identifierRow, listOf(blankNameRow, missingNameCellRow)),
            identifierRow,
        )

        assertErrorMessage(result, NO_PRODUCTS_IN_FILE_MESSAGE)
        assertTruncationWarning(result, blankNameRow.rowNumber, maxBlankRows = 1)
    }

    private fun assertTruncationWarning(result: ValidateResult, rowNumber: Int, maxBlankRows: Int) {
        assertThat(result.warning?.rowNumber).isEqualTo(rowNumber)
        assertThat(result.warning?.error?.englishMessage).isEqualTo(
            "We stopped reading your file at row $rowNumber because more than $maxBlankRows " +
                "${if (maxBlankRows == 1) "row" else "rows"} from there on had no product name. Products below that point " +
                "weren’t imported. Remove the empty rows and upload again.",
        )
    }

    private fun productRows(values: List<List<String>>): List<UnvalidatedRow> {
        return values.mapIndexed { index, rowValues ->
            UnvalidatedRow(
                rowNumber = NUM_HEADERS + 1 + index,
                cells = rowValues.mapIndexed { columnIndex, value ->
                    UnvalidatedCell(columnIndex = columnIndex, type = CellType.String, value = value)
                },
            )
        }
    }

    private fun assertErrorMessage(result: ValidateResult, expectedEnglishMessage: String) {
        assertThat(result).isInstanceOfSatisfying(ValidateResult.Error::class.java) { error ->
            assertThat(error.error.englishMessage).isEqualTo(expectedEnglishMessage)
        }
    }

    private fun validateHeader(columnIdentifiers: List<String>): ValidateResult {
        val identifierRow = identifierRow(columnIdentifiers)
        val sheet = sheetWithIdentifierRow(
            identifierRow = identifierRow,
            productRows = listOf(productRow(listOf("Cotton Crew Tee"))),
        )
        return fileLevelValidator.validate(BULK_UPLOADER, sheet, identifierRow)
    }

    private fun errorMessageOf(result: ValidateResult): String? {
        return (result as? ValidateResult.Error)?.error?.englishMessage
    }

    private fun identifierRow(columnIdentifiers: List<String>): UnvalidatedRow {
        return UnvalidatedRow(
            rowNumber = IDENTIFIER_ROW_INDEX + 1,
            cells = columnIdentifiers.mapIndexed { index, identifier ->
                UnvalidatedCell(columnIndex = index, type = CellType.String, value = identifier)
            },
        )
    }

    private fun productRow(values: List<String>): UnvalidatedRow = productRows(listOf(values)).single()

    private fun sheetWithIdentifierRow(
        identifierRow: UnvalidatedRow,
        productRows: List<UnvalidatedRow>,
    ): UnvalidatedSheet {
        val headerRows = (1 until NUM_HEADERS).map { rowNumber ->
            UnvalidatedRow(rowNumber = rowNumber, cells = listOf())
        }
        return UnvalidatedSheet(
            name = "Products",
            rows = headerRows + identifierRow + productRows,
        )
    }
}
