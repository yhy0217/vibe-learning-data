package com.faire.catalogs.bulk_products.images

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.result.XlsxError
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

private const val URL = "https://cdn.example.com/a.jpg"
private const val IMAGE_FORMULA = "_xlfn.IMAGE(\"$URL\")"
private const val HYPERLINK_FORMULA = "HYPERLINK(\"$URL\",\"Front\")"

private val IDENTIFIER_ROW = UnvalidatedRow(
    rowNumber = 1,
    cells = listOf("product_name", "option_image", "product_images", "product_images_for_validation")
        .mapIndexed { index, identifier -> UnvalidatedCell(index, CellType.String, identifier) },
)
private val READ_ERROR = XlsxError(englishMessage = "We couldn’t read the value in cell A2.", localizedMessage = "A2")

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImageFormulaCellResolverTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "IMAGE(\"$URL\")",
            "=IMAGE(\"$URL\")",
            "_xlfn.IMAGE(\"$URL\")",
            "_xlfn.IMAGE(\"$URL\",\"Front of the mug\",3,200,200)",
            "_xludf.IMAGE(\"$URL\")",
            "image( \"$URL\" , 1)",
            "HYPERLINK(\"$URL\",\"Front\")",
            "HYPERLINK(\"$URL\")",
            "IMAGE(\" $URL \")",
        ],
    )
    fun `readUrl should return the quoted first argument of an image or hyperlink formula`(formula: String) {
        assertThat(ImageFormulaCellResolver.readUrl(formula)).isEqualTo(URL)
    }

    @Test
    fun `readUrl should unescape doubled quotes inside the argument`() {
        assertThat(ImageFormulaCellResolver.readUrl("IMAGE(\"https://cdn.example.com/a\"\"b.jpg\")"))
            .isEqualTo("https://cdn.example.com/a\"b.jpg")
    }

    @Test
    fun `readUrl should read a long argument and return null for a formula longer than Excel allows`() {
        val longUrl = "https://cdn.example.com/${"a".repeat(8000)}.jpg"
        val tooLongUrl = "https://cdn.example.com/${"a".repeat(20_000)}.jpg"

        assertThat(ImageFormulaCellResolver.readUrl("IMAGE(\"$longUrl\")")).isEqualTo(longUrl)
        assertThat(ImageFormulaCellResolver.readUrl("IMAGE(\"$tooLongUrl\")")).isNull()
    }

    @Test
    fun `readUrl should read an argument of doubled quotes at Excel's formula limit without overflowing the stack`() {
        val formula = "IMAGE(\"${"\"\"".repeat(4_091)}\")"

        assertThat(ImageFormulaCellResolver.readUrl(formula)).isEqualTo("\"".repeat(4_091))
    }

    /**
     * Each expected result is what the `URL_FORMULA_REGEX` pattern this scanner replaced returns for the same formula,
     * so the table pins the scanner to the regex's contract. An empty expected value means no URL is read.
     */
    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "=IMAGE(\"https://x/a.jpg\")                 | https://x/a.jpg",
            "' = _xlfn.IMAGE( \"https://x/a.jpg\" , 1)'  | https://x/a.jpg",
            "HYPERLINK(\"https://x/a.jpg\",\"label\")    | https://x/a.jpg",
            "IMAGE(\"a\"\"b\")                           | a\"b",
            "IMAGE(\"\")                                 |",
            "IMAGE(\"https://x                          |",
            "IMAGE \"https://x\")                        |",
            "IMG(\"x\")                                  |",
            "IMAGE(A1)                                   |",
            "IMAGE(\"https://x/\"&A1)                     |",
            "image(\"https://x/a.jpg\")                  | https://x/a.jpg",
            "Hyperlink(\"https://x/a.jpg\")              | https://x/a.jpg",
            "_XLFN.image(\"https://x/a.jpg\")            | https://x/a.jpg",
            "_xludf.HYPERLINK(\"https://x/a.jpg\")       | https://x/a.jpg",
            "\u0131mage(\"https://x/a.jpg\")             | https://x/a.jpg",
            "HYPERLIN\u212A(\"https://x/a.jpg\")         | https://x/a.jpg",
            "'\u000BIMAGE(\"https://x/a.jpg\")'          | https://x/a.jpg",
            "'\u00A0IMAGE(\"https://x/a.jpg\")'          |",
        ],
    )
    fun `readUrl should accept and reject formulas exactly as the regex it replaced did`(formula: String, expectedUrl: String?) {
        assertThat(ImageFormulaCellResolver.readUrl(formula)).isEqualTo(expectedUrl)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "IMAGE(A2)",
            "IMAGE(Sheet2!A1)",
            "IMAGE('Photos'!B2)",
            "IMAGE(\"https://cdn.example.com/\"&A2)",
            "IMAGE(CONCATENATE(\"https://cdn.example.com/\",A2))",
            "HYPERLINK(B2,\"Front\")",
            "IMAGE(\"\")",
            "IMAGE(\"$URL\"",
            "CONCATENATE(\"$URL\")",
            "IFERROR(IMAGE(\"$URL\"),\"\")",
            "1+1",
        ],
    )
    fun `readUrl should return null when the formula has no quoted first image or hyperlink argument`(formula: String) {
        assertThat(ImageFormulaCellResolver.readUrl(formula)).isNull()
    }

    @Test
    fun `a URL read from a formula should split like a typed URL`() {
        val url = ImageFormulaCellResolver.readUrl("_xlfn.IMAGE(\"$URL\",\"Front\")")

        assertThat(ImageCellSplitter.split(checkNotNull(url), uploadedFileNames = setOf())).containsExactly(URL)
    }

    @Test
    fun `resolve should read the URL of image and hyperlink formulas in every image column`() {
        val sheet = sheetWithDataRow(
            IDENTIFIER_ROW,
            UnvalidatedCell(1, CellType.String, "", formula = IMAGE_FORMULA, readError = READ_ERROR),
            UnvalidatedCell(2, CellType.String, "Front", formula = HYPERLINK_FORMULA),
            UnvalidatedCell(3, CellType.String, "", formula = "IMAGE(\"$URL\")"),
        )

        with(resolvedSheet(sheet).rows.last().cells) {
            assertThat(map { it.value }).containsExactly(URL, URL, URL)
            assertThat(map { it.readError }).containsOnlyNulls()
        }
    }

    @Test
    fun `resolve should find image columns by identifier position as the sheet parser does when a cell is missing`() {
        val identifierRowWithGap = UnvalidatedRow(
            rowNumber = 1,
            cells = listOf(
                UnvalidatedCell(0, CellType.String, "product_name"),
                UnvalidatedCell(2, CellType.String, "product_images"),
            ),
        )
        val sheet = sheetWithDataRow(
            identifierRowWithGap,
            UnvalidatedCell(1, CellType.String, "Front", formula = HYPERLINK_FORMULA),
            UnvalidatedCell(2, CellType.String, "Back", formula = HYPERLINK_FORMULA),
        )

        assertThat(resolvedSheet(sheet, identifierRowWithGap).dataRowValues()).containsExactly(URL, "Back")
    }

    @ParameterizedTest
    @CsvSource(
        "0, 'HYPERLINK(\"$URL\",\"Front\")'",
        "2, 'HYPERLINK(A2,\"Front\")'",
    )
    fun `resolve should keep the value of a formula it reads no URL from`(columnIndex: Int, formula: String) {
        val sheet = sheetWithDataRow(IDENTIFIER_ROW, UnvalidatedCell(columnIndex, CellType.String, "Front", formula = formula))

        assertThat(resolvedSheet(sheet).dataRowValues()).containsExactly("Front")
    }

    @ParameterizedTest
    @CsvSource(
        "0, _xlfn.IMAGE(\"$URL\"), true",
        "1, _xlfn.IMAGE(A2), true",
        "1, _xlfn.IMAGE(\"$URL\"), false",
    )
    fun `resolve should fail the sheet with the read error of an unreadable formula it reads no URL from`(
        columnIndex: Int,
        formula: String,
        hasIdentifierRow: Boolean,
    ) {
        val sheet = sheetWithDataRow(
            IDENTIFIER_ROW,
            UnvalidatedCell(columnIndex, CellType.String, "", formula = formula, readError = READ_ERROR),
        )

        assertThat(ImageFormulaCellResolver.resolve(sheet, IDENTIFIER_ROW.takeIf { hasIdentifierRow }))
            .isEqualTo(ImageFormulaCellResolver.Result.Error(READ_ERROR))
    }

    @Test
    fun `resolve should return the same sheet when no cell kept formula text`() {
        val sheet = sheetWithDataRow(IDENTIFIER_ROW, UnvalidatedCell(1, CellType.String, URL))

        assertThat(resolvedSheet(sheet)).isSameAs(sheet)
    }

    private fun sheetWithDataRow(identifierRow: UnvalidatedRow, vararg cells: UnvalidatedCell): UnvalidatedSheet {
        return UnvalidatedSheet(
            name = "Products",
            rows = listOf(identifierRow, UnvalidatedRow(rowNumber = 2, cells = cells.toList())),
        )
    }

    private fun resolvedSheet(sheet: UnvalidatedSheet, identifierRow: UnvalidatedRow = IDENTIFIER_ROW): UnvalidatedSheet {
        val result = ImageFormulaCellResolver.resolve(sheet, identifierRow)
        return (result as ImageFormulaCellResolver.Result.Success).sheet
    }

    private fun UnvalidatedSheet.dataRowValues(): List<String> = rows.last().cells.map { it.value }
}
