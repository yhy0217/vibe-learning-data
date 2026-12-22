package com.faire.catalogs.bulk_products.annotated_workbook

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedRow
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedRowSelection
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookContent
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookGenerator
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookLabels
import com.faire.catalogs.bulk_products.annotated_workbook.service.ImportRowResult
import com.faire.catalogs.bulk_products.service.ImportResultColumnIdentifier
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportIssue.Code.CODE_UNKNOWN
import com.faire.proto.data.BulkProductImportIssue.Code.FILE_TRUNCATED
import com.faire.proto.data.BulkProductImportIssue.Code.FILE_UNKNOWN_COLUMN
import com.faire.proto.data.BulkProductImportIssue.Code.GROUP_REQUIRED_MISSING
import com.faire.proto.data.BulkProductImportIssue.Code.ID_NAME_EXISTS
import org.apache.poi.common.usermodel.HyperlinkType
import org.apache.poi.ss.SpreadsheetVersion
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.Row
import org.apache.poi.ss.usermodel.Sheet
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.xssf.streaming.SXSSFWorkbook
import org.apache.poi.xssf.usermodel.XSSFSheet
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

private const val PRODUCTS_SHEET = "Products"
private const val IMPORT_ISSUES_SHEET = "Import issues"
private const val REAL_V1_TEMPLATE = "/bulk_product_spreadsheets/blank_row_in_middle.xlsx"
private const val NAME_EXISTS_MESSAGE = "Product with name already exists"
private const val MISSING_TYPE_MESSAGE = "Product Type is missing"
private const val MISSING_PRICE_MESSAGE = "Wholesale Price is missing"
private const val DRAFT_NOTE = "Saved as Draft: missing image"
private const val FILE_ERROR_MESSAGE = "Unidentified column(s): F"
private const val BRAND_TOKEN_VALUE = "p_brand_supplied"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class AnnotatedWorkbookGeneratorTest {
    private val formatter = DataFormatter()
    private val labels = AnnotatedWorkbookLabels(
        resultHeader = "Result",
        issuesHeader = "Issues",
        issueCodesHeader = "Issue codes",
        importIssuesSheetName = IMPORT_ISSUES_SHEET,
        rowResults = ImportRowResult.entries.associateWith { "label ${it.name}" },
    )
    private val createdToken = Token.generate<PRODUCT>().id

    @Test
    fun `real v1 template gets the result columns after its last column and keeps its other sheets`() {
        val original = checkNotNull(javaClass.getResourceAsStream(REAL_V1_TEMPLATE)).readBytes()
        val content = content(
            rows = mapOf(
                4 to AnnotatedRow(ImportRowResult.CREATED, listOf(), createdToken),
                6 to AnnotatedRow(ImportRowResult.NOT_IMPORTED, listOf(issue(NAME_EXISTS_MESSAGE, ID_NAME_EXISTS)), null),
            ),
        )

        val annotated = annotate(original, content)

        assertThat(annotated.map { it.sheetName })
            .containsExactly("Instructions", PRODUCTS_SHEET, "Column Definitions", "Data Options")
        val products = annotated.getSheet(PRODUCTS_SHEET)
        assertThat(products.dataValidations).hasSameSizeAs(workbook(original).getSheet(PRODUCTS_SHEET).dataValidations)
        assertThat(products.textRow(3).takeLast(3)).containsExactlyElementsOf(reservedIdentifiers())
        assertThat(products.textAt(1, 30)).isEqualTo("Result")
        assertThat(products.textAt(1, 31)).isEqualTo("Issues")
        assertThat(products.textAt(1, 32)).isEqualTo("Issue codes")
        assertThat(products.textAt(4, 30)).isEqualTo("label CREATED")
        assertThat(products.textAt(4, 2)).isEqualTo("TesM1_variations_1")
        assertThat(products.textAt(6, 30)).isEqualTo("label NOT_IMPORTED")
        assertThat(products.textAt(6, 31)).isEqualTo(NAME_EXISTS_MESSAGE)
        assertThat(products.textAt(6, 32)).isEqualTo(ID_NAME_EXISTS.name)
        assertThat((5..10).filter { it != 6 }.map { products.textAt(it, 30) }).containsOnly("")
    }

    @Test
    fun `issues of a row are joined one per line with their distinct known codes`() {
        val content = content(
            rows = mapOf(
                4 to AnnotatedRow(
                    result = ImportRowResult.NOT_IMPORTED,
                    issues = listOf(
                        issue(MISSING_TYPE_MESSAGE, GROUP_REQUIRED_MISSING),
                        issue(MISSING_PRICE_MESSAGE, GROUP_REQUIRED_MISSING),
                        issue(NAME_EXISTS_MESSAGE, null),
                        issue(DRAFT_NOTE, CODE_UNKNOWN),
                    ),
                    createdProductToken = null,
                ),
            ),
        )

        val products = annotate(v1Template(), content).getSheet(PRODUCTS_SHEET)

        assertThat(products.textAt(4, 5))
            .isEqualTo("$MISSING_TYPE_MESSAGE\n$MISSING_PRICE_MESSAGE\n$NAME_EXISTS_MESSAGE\n$DRAFT_NOTE")
        assertThat(products.getRow(3).getCell(5).cellStyle.wrapText).isTrue()
        assertThat(products.textAt(4, 6)).isEqualTo(GROUP_REQUIRED_MISSING.name)
    }

    @Test
    fun `validation only template is annotated below its fifth header row`() {
        val original = workbookBytes {
            createSheet(PRODUCTS_SHEET).apply {
                writeRow(0, "Mandatory", "Optional")
                writeRow(1, "Product Name", "Product Type")
                writeRow(2, "The name", "The type")
                writeRow(3, "Example: Mug", "Example: Mug")
                writeRow(4, PRODUCT_NAME.value, PRODUCT_TYPE.value).zeroHeight = true
                writeRow(5, "Broken Mug", "")
                writeRow(6, "Fine Mug", "Mug")
            }
        }
        val content = content(
            rows = mapOf(6 to AnnotatedRow(ImportRowResult.NOT_IMPORTED, listOf(issue(MISSING_TYPE_MESSAGE, null)), null)),
            resultForRowsWithoutOutcome = null,
        )

        val products = annotate(original, content).getSheet(PRODUCTS_SHEET)

        assertThat(products.textRow(5)).containsExactlyElementsOf(
            listOf(PRODUCT_NAME.value, PRODUCT_TYPE.value) + reservedIdentifiers(),
        )
        assertThat(products.getRow(4).zeroHeight).isTrue()
        assertThat(products.textAt(1, 2)).isEqualTo("Result")
        assertThat(products.textAt(6, 2)).isEqualTo("label NOT_IMPORTED")
        assertThat(products.textAt(6, 3)).isEqualTo(MISSING_TYPE_MESSAGE)
        assertThat(products.textAt(7, 2)).isEmpty()
    }

    @Test
    fun `mapped linesheet uses the reserved identifiers as its only header`() {
        val original = workbookBytes {
            createSheet(PRODUCTS_SHEET).apply {
                writeRow(0, PRODUCT_NAME.value, PRODUCT_TYPE.value)
                writeRow(1, "Shopify Mug", "Mug")
                writeRow(2, "Shopify Cup")
            }
        }
        val content = content(
            rows = mapOf(
                2 to AnnotatedRow(ImportRowResult.CREATED, listOf(), createdToken),
                3 to AnnotatedRow(ImportRowResult.NOT_IMPORTED, listOf(issue(MISSING_TYPE_MESSAGE, null)), null),
            ),
        )

        val products = annotate(original, content).getSheet(PRODUCTS_SHEET)

        assertThat(products.textRow(1)).containsExactlyElementsOf(
            listOf(PRODUCT_NAME.value, PRODUCT_TYPE.value) + reservedIdentifiers(),
        )
        assertThat(products.textAt(2, 2)).isEqualTo("label CREATED")
        assertThat(products.textAt(3, 3)).isEqualTo(MISSING_TYPE_MESSAGE)
    }

    @Test
    fun `brand edited file keeps its extra columns sheets and formulas`() {
        val original = workbookBytes {
            createSheet("Brand notes").writeRow(0, "Keep me")
            createSheet(PRODUCTS_SHEET).apply {
                writeRow(0, "Product Name", "Product Type", null, "My supplier")
                writeRow(1, "Mandatory", "Mandatory")
                writeRow(2, PRODUCT_NAME.value, PRODUCT_TYPE.value)
                writeRow(3, "Blue Mug", "Mug", null, "ACME").createCell(4).cellFormula = "LEN(A4)"
            }
        }
        val content = content(
            rows = mapOf(4 to AnnotatedRow(ImportRowResult.NOT_IMPORTED, listOf(issue(NAME_EXISTS_MESSAGE, null)), null)),
        )

        val annotated = annotate(original, content)

        assertThat(annotated.getSheet("Brand notes").textAt(1, 0)).isEqualTo("Keep me")
        val products = annotated.getSheet(PRODUCTS_SHEET)
        assertThat(products.textAt(1, 3)).isEqualTo("My supplier")
        assertThat(products.textAt(4, 3)).isEqualTo("ACME")
        assertThat(products.getRow(3).getCell(4).cellFormula).isEqualTo("LEN(A4)")
        assertThat(products.getRow(2).getCell(5).stringCellValue).isEqualTo(ImportResultColumnIdentifier.RESULT.value)
        assertThat(products.textAt(4, 5)).isEqualTo("label NOT_IMPORTED")
        assertThat(products.textAt(4, 6)).isEqualTo(NAME_EXISTS_MESSAGE)
    }

    @Test
    fun `rows without an outcome get the fallback result and blank rows stay blank`() {
        val original = workbookBytes {
            createSheet(PRODUCTS_SHEET).apply {
                writeHeaderRows(PRODUCT_NAME.value, PRODUCT_TYPE.value)
                writeRow(3, "Unprocessed Mug", "Mug")
                writeRow(4, "", "")
                writeRow(6, "After truncation", "")
            }
        }

        val products = annotate(original, content(rows = mapOf())).getSheet(PRODUCTS_SHEET)

        assertThat(products.textAt(4, 2)).isEqualTo("label NOT_PROCESSED")
        assertThat(products.textAt(5, 2)).isEmpty()
        assertThat(products.getRow(5)).isNull()
        assertThat(products.textAt(7, 2)).isEqualTo("label NOT_PROCESSED")
        assertThat(products.textAt(4, 3)).isEmpty()
    }

    @Test
    fun `created product token fills only empty token cells`() {
        val content = content(
            rows = mapOf(
                4 to AnnotatedRow(ImportRowResult.CREATED, listOf(), createdToken),
                5 to AnnotatedRow(ImportRowResult.SAVED_AS_DRAFT, listOf(issue(DRAFT_NOTE, null)), createdToken),
                6 to AnnotatedRow(ImportRowResult.CREATED, listOf(), createdToken),
                7 to AnnotatedRow(ImportRowResult.UPDATED, listOf(), null),
            ),
        )

        val products = annotate(v1Template(), content).getSheet(PRODUCTS_SHEET)

        assertThat((4..7).map { products.textAt(it, 0) })
            .containsExactly(createdToken, createdToken, BRAND_TOKEN_VALUE, BRAND_TOKEN_VALUE)
    }

    @Test
    fun `created product token replaces an empty inline string cell from a generated file`() {
        val original = SXSSFWorkbook().use { workbook ->
            workbook.createSheet(PRODUCTS_SHEET).apply {
                writeHeaderRows(*v1Identifiers().toTypedArray())
                writeRow(3, "", "Created Mug", "Active", "Mug")
            }
            workbook.toBytes()
        }
        val content = content(rows = mapOf(4 to AnnotatedRow(ImportRowResult.CREATED, listOf(), createdToken)))

        val products = annotate(original, content).getSheet(PRODUCTS_SHEET)

        assertThat(products.textAt(4, 0)).isEqualTo(createdToken)
        assertThat(products.textAt(4, 4)).isEqualTo("label CREATED")
    }

    @Test
    fun `file level issues are written to an import issues sheet`() {
        val content = content(
            rows = mapOf(),
            fileIssues = listOf(
                issue(FILE_ERROR_MESSAGE, FILE_UNKNOWN_COLUMN),
                issue(FILE_ERROR_MESSAGE, FILE_UNKNOWN_COLUMN),
                issue("We stopped processing the file at line 30", FILE_TRUNCATED),
            ),
        )

        val annotated = annotate(v1Template(), content)

        assertThat(annotated.map { it.sheetName }).containsExactly(PRODUCTS_SHEET, IMPORT_ISSUES_SHEET)
        val importIssues = annotated.getSheet(IMPORT_ISSUES_SHEET)
        assertThat(importIssues.textRow(1)).containsExactly("Issues", "Issue codes")
        assertThat(importIssues.textRow(2)).containsExactly(FILE_ERROR_MESSAGE, FILE_UNKNOWN_COLUMN.name)
        assertThat(importIssues.textRow(3)).containsExactly("We stopped processing the file at line 30", FILE_TRUNCATED.name)
        assertThat(importIssues.lastRowNum).isEqualTo(2)
    }

    @Test
    fun `annotating an annotated file replaces its result columns and import issues sheet`() {
        val firstPass = annotate(
            v1Template(),
            content(
                rows = mapOf(4 to AnnotatedRow(ImportRowResult.NOT_IMPORTED, listOf(issue(NAME_EXISTS_MESSAGE, null)), null)),
                fileIssues = listOf(issue(FILE_ERROR_MESSAGE, null)),
            ),
        ).toBytes()

        val secondPass = annotate(
            firstPass,
            content(rows = mapOf(4 to AnnotatedRow(ImportRowResult.UPDATED, listOf(), null))),
        )

        assertThat(secondPass.map { it.sheetName }).containsExactly(PRODUCTS_SHEET)
        val products = secondPass.getSheet(PRODUCTS_SHEET)
        assertThat(products.textRow(3)).containsExactlyElementsOf(v1Identifiers() + reservedIdentifiers())
        assertThat(products.textAt(4, 4)).isEqualTo("label UPDATED")
        assertThat(products.textAt(4, 5)).isEmpty()
    }

    @Test
    fun `issues longer than the excel cell limit are truncated`() {
        val longMessage = "x".repeat(1024)
        val issues = (1..40).map { issue("$it $longMessage", null) }
        val content = content(rows = mapOf(4 to AnnotatedRow(ImportRowResult.NOT_IMPORTED, issues, null)))

        val products = annotate(v1Template(), content).getSheet(PRODUCTS_SHEET)

        val text = products.textAt(4, 5)
        assertThat(text).hasSize(SpreadsheetVersion.EXCEL2007.maxTextLength)
        assertThat(text).endsWith("…")
    }

    @Test
    fun `failed only selection keeps whole failed products contiguous and drops the rest`() {
        val content = content(rows = multiProductAnnotations(), rowSelection = selection(4, 5, 8, 11))

        val annotated = annotate(multiProductFile(), content)

        val products = annotated.getSheet(PRODUCTS_SHEET)
        assertThat(products.textRow(3)).containsExactlyElementsOf(v1Identifiers() + reservedIdentifiers())
        assertThat((4..9).map { products.textAt(it, 1) to products.textAt(it, 4) }).containsExactly(
            "Mug A" to "label NOT_IMPORTED",
            "mug a " to "label NOT_IMPORTED",
            "Mug C" to "label NOT_IMPORTED",
            "Mug C" to "label NOT_PROCESSED",
            "Mug D" to "label UPDATED",
            "Mug D renamed" to "label NOT_IMPORTED",
        )
        assertThat(products.lastRowNum).isEqualTo(8)
        assertThat(products.getRow(6).getCell(3).cellFormula).isEqualTo("LEN(B7)")
        assertThat(annotated.getSheet("Instructions").textAt(1, 0)).isEqualTo("Keep me")
    }

    @Test
    fun `mixed selection keeps each selected product once in its original order`() {
        val content = content(rows = multiProductAnnotations(), rowSelection = selection(9, 6))

        val products = annotate(multiProductFile(), content).getSheet(PRODUCTS_SHEET)

        assertThat((4..6).map { products.textAt(it, 1) }).containsExactly("Mug B", "Mug C", "Mug C")
        assertThat(products.textAt(4, 0)).isEqualTo(createdToken)
        assertThat(products.lastRowNum).isEqualTo(5)
    }

    @Test
    fun `hyperlinks follow their moved rows and are dropped with removed rows`() {
        val original = workbookBytes {
            createSheet(PRODUCTS_SHEET).apply {
                writeHeaderRows(*v1Identifiers().toTypedArray())
                writeRow(3, "", "Mug B", "Active", "Mug")
                writeRow(4, "", "Mug C", "Active", "Mug")
                addHyperlink(3, 3, "https://example.com/b.jpg")
                addHyperlink(4, 3, "https://example.com/c.jpg")
            }
        }
        val content = content(rows = mapOf(), rowSelection = selection(5))

        val products = annotate(original, content).getSheet(PRODUCTS_SHEET) as XSSFSheet

        assertThat(products.hyperlinkList.map { it.cellRef to it.address }).containsExactly("D4" to "https://example.com/c.jpg")
    }

    @Test
    fun `selection with no matching rows keeps only the header rows`() {
        val content = content(rows = multiProductAnnotations(), rowSelection = selection(99))

        val products = annotate(multiProductFile(), content).getSheet(PRODUCTS_SHEET)

        assertThat(products.lastRowNum).isEqualTo(2)
    }

    @Test
    fun `workbook without the product sheet only gets the import issues sheet`() {
        val original = workbookBytes { createSheet("Sheet1").writeRow(0, "hello") }
        val content = content(rows = mapOf(), fileIssues = listOf(issue("Products sheet is missing", null)))

        val annotated = annotate(original, content)

        assertThat(annotated.map { it.sheetName }).containsExactly("Sheet1", IMPORT_ISSUES_SHEET)
        assertThat(annotated.getSheet("Sheet1").textRow(1)).containsExactly("hello")
    }

    private fun annotate(original: ByteArray, content: AnnotatedWorkbookContent): Workbook {
        return workbook(AnnotatedWorkbookGenerator.addImportResults(original.inputStream(), content, labels))
    }

    private fun content(
        rows: Map<Int, AnnotatedRow>,
        fileIssues: List<BulkProductImportIssue> = listOf(),
        resultForRowsWithoutOutcome: ImportRowResult? = ImportRowResult.NOT_PROCESSED,
        rowSelection: AnnotatedRowSelection? = null,
    ): AnnotatedWorkbookContent {
        return AnnotatedWorkbookContent(
            productSheetName = PRODUCTS_SHEET,
            rows = rows,
            fileIssues = fileIssues,
            resultForRowsWithoutOutcome = resultForRowsWithoutOutcome,
            rowSelection = rowSelection,
        )
    }

    private fun selection(vararg rowNumbers: Int): AnnotatedRowSelection {
        return AnnotatedRowSelection(rowNumbers = rowNumbers.toSet(), productNameColumnIdentifiers = setOf(PRODUCT_NAME.value))
    }

    private fun multiProductFile(): ByteArray {
        return workbookBytes {
            createSheet("Instructions").writeRow(0, "Keep me")
            createSheet(PRODUCTS_SHEET).apply {
                writeHeaderRows(*v1Identifiers().toTypedArray())
                writeRow(3, "", "Mug A", "Active", "Mug")
                writeRow(4, "", "mug a ", "Active", "Mug")
                writeRow(5, "", "Mug B", "Active", "Mug")
                writeRow(6, "", "", "", "")
                writeRow(7, "", "Mug C", "Active", "Mug")
                writeRow(8, "", "Mug C", "Active").createCell(3).cellFormula = "LEN(B9)"
                writeRow(9, BRAND_TOKEN_VALUE, "Mug D", "Active", "Mug")
                writeRow(10, BRAND_TOKEN_VALUE, "Mug D renamed", "Active", "Mug")
            }
        }
    }

    private fun multiProductAnnotations(): Map<Int, AnnotatedRow> {
        val failed = AnnotatedRow(ImportRowResult.NOT_IMPORTED, listOf(issue(MISSING_TYPE_MESSAGE, null)), null)
        return mapOf(
            4 to failed,
            5 to failed,
            6 to AnnotatedRow(ImportRowResult.CREATED, listOf(), createdToken),
            8 to failed,
            10 to AnnotatedRow(ImportRowResult.UPDATED, listOf(), null),
            11 to failed,
        )
    }

    private fun Sheet.addHyperlink(rowIndex: Int, columnIndex: Int, url: String) {
        getRow(rowIndex).createCell(columnIndex).apply {
            setCellValue(url)
            hyperlink = workbook.creationHelper.createHyperlink(HyperlinkType.URL).apply { address = url }
        }
    }

    private fun v1Template(): ByteArray {
        return workbookBytes {
            createSheet(PRODUCTS_SHEET).apply {
                writeHeaderRows(*v1Identifiers().toTypedArray())
                writeRow(3, "", "Created Mug", "Active", "Mug")
                writeRow(4, "", "Draft Mug", "Active", "Mug")
                writeRow(5, BRAND_TOKEN_VALUE, "Odd Mug", "Active", "Mug")
                writeRow(6, BRAND_TOKEN_VALUE, "Updated Mug", "Active", "Mug")
            }
        }
    }

    private fun v1Identifiers(): List<String> {
        return listOf(PRODUCT_TOKEN.value, PRODUCT_NAME.value, STATUS_V2.value, PRODUCT_TYPE.value)
    }

    private fun reservedIdentifiers(): List<String> = ImportResultColumnIdentifier.entries.map { it.value }

    private fun issue(message: String, code: BulkProductImportIssue.Code?): BulkProductImportIssue {
        return BulkProductImportIssue(code = code, message = message)
    }

    private fun Sheet.writeHeaderRows(vararg identifiers: String) {
        writeRow(0, *identifiers.map { "Header $it" }.toTypedArray())
        writeRow(1, *identifiers.map { "Mandatory" }.toTypedArray())
        writeRow(2, *identifiers).zeroHeight = true
    }

    private fun Sheet.writeRow(rowIndex: Int, vararg values: String?): Row {
        val row = createRow(rowIndex)
        for ((columnIndex, value) in values.withIndex()) {
            if (value != null) {
                row.createCell(columnIndex).setCellValue(value)
            }
        }
        return row
    }

    private fun Sheet.textRow(rowNumber: Int): List<String> {
        return getRow(rowNumber - 1).map { formatter.formatCellValue(it) }
    }

    private fun Sheet.textAt(rowNumber: Int, columnIndex: Int): String {
        return formatter.formatCellValue(getRow(rowNumber - 1)?.getCell(columnIndex))
    }

    private fun workbookBytes(build: Workbook.() -> Unit): ByteArray {
        return XSSFWorkbook().use { workbook ->
            workbook.build()
            workbook.toBytes()
        }
    }

    private fun Workbook.toBytes(): ByteArray {
        val output = ByteArrayOutputStream()
        write(output)
        return output.toByteArray()
    }

    private fun workbook(bytes: ByteArray): Workbook = XSSFWorkbook(bytes.inputStream())
}
