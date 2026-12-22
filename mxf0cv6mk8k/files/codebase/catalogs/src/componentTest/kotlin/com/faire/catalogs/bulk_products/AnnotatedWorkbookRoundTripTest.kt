package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedRow
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedRowSelection
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookContent
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookGenerator.addImportResults
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookLabels
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookLabelsProvider
import com.faire.catalogs.bulk_products.annotated_workbook.service.ImportRowResult
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunker
import com.faire.catalogs.bulk_products.service.ChunkerKeyValidator
import com.faire.catalogs.bulk_products.service.ColumnSetGeneratorProvider
import com.faire.catalogs.bulk_products.service.FileLevelValidator
import com.faire.catalogs.bulk_products.service.FileLevelValidator.ValidateResult
import com.faire.catalogs.bulk_products.service.KeyColumnProvider
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductSheetExtractor
import com.faire.catalogs.bulk_products.service.ProductSheetExtractor.ExtractionResult
import com.faire.catalogs.bulk_products.service.ProductSheetParser
import com.faire.catalogs.bulk_products.service.key
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.LocaleKey
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import com.faire.xlsx.readers.ReadResult
import com.faire.xlsx.readers.SheetResult
import com.faire.xlsx.readers.XlsxReader
import com.faire.xlsx.sheets.UnvalidatedSheet
import jakarta.inject.Inject
import org.apache.poi.ss.usermodel.Sheet
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream

private const val PRODUCTS_SHEET = "Products"
private const val CREATED_NAME = "Created Mug"
private const val FAILED_NAME = "Failed Mug"
private const val CLEAN_NAME = "Clean Mug"
private const val DESCRIPTION = "A mug"
private const val MISSING_DESCRIPTION_MESSAGE = "Description is missing"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class AnnotatedWorkbookRoundTripTest {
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
    private lateinit var xlsxReader: XlsxReader

    @Inject
    private lateinit var productSheetExtractor: ProductSheetExtractor

    @Inject
    private lateinit var fileLevelValidator: FileLevelValidator

    @Inject
    private lateinit var productSheetParser: ProductSheetParser

    @Inject
    private lateinit var bulkProductsSheetProductChunker: BulkProductsSheetProductChunker

    @Inject
    private lateinit var chunkerKeyValidator: ChunkerKeyValidator

    @Inject
    private lateinit var annotatedWorkbookLabelsProvider: AnnotatedWorkbookLabelsProvider

    private val createdToken = Token.generate<PRODUCT>().id

    @Test
    fun `annotated file re-uploads with the result columns ignored and created rows keyed by their token`() {
        val annotated = addImportResults(uploadedFile().inputStream(), content(rowSelection = null), labels())

        val reUpload = reUpload(annotated)

        assertThat(reUpload.headerRow).endsWith("Result", "Issues", "Issue codes")
        assertThat(reUpload.parsedRowKeys).containsExactly(
            4 to createdToken,
            5 to FAILED_NAME,
            6 to FAILED_NAME,
            7 to CLEAN_NAME,
        )
        assertThat(reUpload.chunkRowNumbers).containsExactly(listOf(4), listOf(5, 6), listOf(7))
    }

    @Test
    fun `failed only annotated file re-uploads as contiguous whole products`() {
        val selection = AnnotatedRowSelection(rowNumbers = setOf(6), productNameColumnIdentifiers = setOf(PRODUCT_NAME.value))
        val annotated = addImportResults(uploadedFile().inputStream(), content(rowSelection = selection), labels())

        val reUpload = reUpload(annotated)

        assertThat(reUpload.parsedRowKeys).containsExactly(4 to FAILED_NAME, 5 to FAILED_NAME)
        assertThat(reUpload.chunkRowNumbers).containsExactly(listOf(4, 5))
    }

    @Test
    fun `old templates use the first nonblank name and description in each row`() {
        val identifiers = listOf(
            PRODUCT_NAME_ENGLISH,
            PRODUCT_DESCRIPTION_ENGLISH,
            PRODUCT_NAME_ENGLISH,
            PRODUCT_DESCRIPTION_ENGLISH,
        )
        val workbook = writeWorkbook(
            identifiers,
            listOf(
                listOf(CREATED_NAME, DESCRIPTION, "", ""),
                listOf(CLEAN_NAME, DESCRIPTION, FAILED_NAME, MISSING_DESCRIPTION_MESSAGE),
                listOf(" ", "", CLEAN_NAME, DESCRIPTION),
            ),
        )
        val productSheet = readProductSheet(workbook)
        val extraction = productSheetExtractor.extractIdentifierRow(productSheet, BULK_UPLOADER)
        val identifierRow = (extraction as ExtractionResult.Success).value

        val chunks = bulkProductsSheetProductChunker.getRowChunksFromSheet(BULK_UPLOADER, productSheet, identifierRow)
        val parsed = productSheetParser.validateAndParse(BULK_UPLOADER, productSheet, identifierRow, RecordingImportLogger())
        val parsedChunks = bulkProductsSheetProductChunker.getRowChunksFromSheet(parsed.sheet, identifierRow)
        val products = parsed.sheet.rows.map { row ->
            row.cells.fold(ProductOrOptionData()) { data, cell -> cell.decorate(data) }
        }

        assertThat(chunks.map { it.keyDisplayName }).containsExactly(CREATED_NAME, CLEAN_NAME)
        assertThat(parsedChunks.map { it.rows.map { row -> row.rowNumber } }).containsExactly(listOf(4), listOf(5, 6))
        assertThat(products.map { it.name to it.description })
            .containsExactly(CREATED_NAME to DESCRIPTION, CLEAN_NAME to DESCRIPTION, CLEAN_NAME to DESCRIPTION)
    }

    private fun content(rowSelection: AnnotatedRowSelection?): AnnotatedWorkbookContent {
        val failed = AnnotatedRow(
            result = ImportRowResult.NOT_IMPORTED,
            issues = listOf(BulkProductImportIssue(message = MISSING_DESCRIPTION_MESSAGE)),
            createdProductToken = null,
        )
        return AnnotatedWorkbookContent(
            productSheetName = PRODUCTS_SHEET,
            rows = mapOf(
                4 to AnnotatedRow(ImportRowResult.CREATED, listOf(), createdToken),
                6 to failed,
                7 to AnnotatedRow(ImportRowResult.UNCHANGED, listOf(), null),
            ),
            fileIssues = listOf(BulkProductImportIssue(message = "Some rows were not processed")),
            resultForRowsWithoutOutcome = ImportRowResult.NOT_PROCESSED,
            rowSelection = rowSelection,
        )
    }

    private fun labels(): AnnotatedWorkbookLabels = annotatedWorkbookLabelsProvider.get(LocaleKey.ENGLISH)

    private fun reUpload(workbook: ByteArray): ReUpload {
        val productSheet = readProductSheet(workbook)
        val extraction = productSheetExtractor.extractIdentifierRow(productSheet, BULK_UPLOADER)
        val identifierRow = (extraction as ExtractionResult.Success).value
        val validation = fileLevelValidator.validate(BULK_UPLOADER, productSheet, identifierRow)
        assertThat(validation)
            .describedAs((validation as? ValidateResult.Error)?.error?.englishMessage.orEmpty())
            .isInstanceOf(ValidateResult.Success::class.java)
        val validatedSheet = (validation as ValidateResult.Success).productSheet
        val parsed = productSheetParser.validateAndParse(BULK_UPLOADER, validatedSheet, identifierRow, RecordingImportLogger())
        val chunks = bulkProductsSheetProductChunker.getRowChunksFromSheet(BULK_UPLOADER, validatedSheet, identifierRow)

        assertThat(validation.warning).isNull()
        assertThat(parsed.errorRowNumbers).isEmpty()
        assertThat(chunkerKeyValidator.deduplicate(chunks).chunksWithErrors).isEmpty()
        return ReUpload(
            headerRow = productSheet.rows.first().cells.map { it.value },
            parsedRowKeys = parsed.sheet.rows.map { it.rowNumber to it.key },
            chunkRowNumbers = chunks.map { chunk -> chunk.rows.map { it.rowNumber } },
        )
    }

    private fun uploadedFile(): ByteArray {
        return writeWorkbook(
            listOf(PRODUCT_TOKEN, PRODUCT_NAME, PRODUCT_DESCRIPTION),
            listOf(
                listOf("", CREATED_NAME, DESCRIPTION),
                listOf("", FAILED_NAME, DESCRIPTION),
                listOf("", FAILED_NAME, ""),
                listOf("", CLEAN_NAME, DESCRIPTION),
            ),
        )
    }

    private fun writeWorkbook(identifiers: List<ProductColumnIdentifier>, rows: List<List<String>>): ByteArray {
        return XSSFWorkbook().use { workbook ->
            workbook.createSheet(PRODUCTS_SHEET).apply {
                writeRow(0, identifiers.map { it.name })
                writeRow(1, identifiers.map { "Mandatory" })
                writeRow(2, identifiers.map(ProductColumnIdentifier::value))
                for ((index, values) in rows.withIndex()) {
                    writeRow(3 + index, values)
                }
            }
            val output = ByteArrayOutputStream()
            workbook.write(output)
            output.toByteArray()
        }
    }

    private data class ReUpload(
        val headerRow: List<String>,
        val parsedRowKeys: List<Pair<Int, String?>>,
        val chunkRowNumbers: List<List<Int>>,
    )

    private fun Sheet.writeRow(rowIndex: Int, values: List<String>) {
        val row = createRow(rowIndex)
        for ((columnIndex, value) in values.withIndex()) { row.createCell(columnIndex).setCellValue(value) }
    }

    private fun readProductSheet(workbook: ByteArray): UnvalidatedSheet {
        val sheets = (xlsxReader.readSheetsFromInputStream(workbook.inputStream()) as ReadResult.Success).sheetResults
        return (sheets.single { it.sheetName == PRODUCTS_SHEET } as SheetResult.Success).sheet
    }
}
