package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.DocumentSheetLoader
import com.faire.catalogs.bulk_products.service.FileLevelValidator
import com.faire.catalogs.bulk_products.service.LoadedProductSheet
import com.faire.catalogs.bulk_products.service.NotAFaireTemplateReason
import com.faire.catalogs.bulk_products.service.ProductSheetExtractor
import com.faire.common.Token
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.documents.InternalDocumentClient
import com.faire.localization.LocaleKey
import com.faire.proto.data.BulkProductImportRun
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.readers.ReadResult
import com.faire.xlsx.readers.SheetResult
import com.faire.xlsx.readers.XlsxReader
import com.faire.xlsx.result.XlsxError
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.ByteArrayInputStream
import java.io.InputStream

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class DocumentSheetLoaderTest {

    private val s3Client = mockk<S3Client>()
    private val internalDocumentClient = mockk<InternalDocumentClient>()
    private val xlsxReader = mockk<XlsxReader>()
    private val bulkUploaderLocalizedStrings = mockk<BulkUploaderLocalizedStrings>()
    private val productSheetExtractor = mockk<ProductSheetExtractor>()
    private val fileLevelValidator = mockk<FileLevelValidator>()

    private val loader = DocumentSheetLoader(
        s3Client = s3Client,
        internalDocumentClient = internalDocumentClient,
        xlsxReader = xlsxReader,
        bulkUploaderLocalizedStrings = bulkUploaderLocalizedStrings,
        productSheetExtractor = productSheetExtractor,
        fileLevelValidator = fileLevelValidator,
    )

    private val documentToken = Token.generate<DOCUMENT>()
    private val localeKey = LocaleKey.ENGLISH
    private val importType = BulkProductImportRun.ImportType.BULK_UPLOADER

    @Test
    fun `returns MissingDocument when document has no file name`() {
        every { internalDocumentClient.getFileNamesByTokens(listOf(documentToken)) } returns mapOf()

        val result = loader.load(documentToken, localeKey, importType, readStoredResultWhenFormulaFails = false)

        assertThat(result).isEqualTo(LoadedProductSheet.MissingDocument)
    }

    @Test
    fun `returns MissingDocument when document file name is blank`() {
        every { internalDocumentClient.getFileNamesByTokens(listOf(documentToken)) } returns mapOf(documentToken to "")

        val result = loader.load(documentToken, localeKey, importType, readStoredResultWhenFormulaFails = false)

        assertThat(result).isEqualTo(LoadedProductSheet.MissingDocument)
    }

    @Test
    fun `returns ReadFailure when xlsx reader throws exception`() {
        every { internalDocumentClient.getFileNamesByTokens(listOf(documentToken)) } returns mapOf(documentToken to "test.xlsx")
        every { s3Client.getDocument(any(), any<(InputStream) -> LoadedProductSheet>()) } answers {
            val callback = secondArg<(InputStream) -> LoadedProductSheet>()
            callback(ByteArrayInputStream(byteArrayOf()))
        }
        every { xlsxReader.readSheetsFromInputStream(any(), false) } throws RuntimeException("corrupted")

        val result = loader.load(documentToken, localeKey, importType, readStoredResultWhenFormulaFails = false)

        assertThat(result).isEqualTo(LoadedProductSheet.ReadFailure)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `passes whether to read stored formula results and formula text to the xlsx reader`(readStoredResultWhenFormulaFails: Boolean) {
        every { internalDocumentClient.getFileNamesByTokens(listOf(documentToken)) } returns mapOf(documentToken to "test.xlsx")
        every { s3Client.getDocument(any(), any<(InputStream) -> LoadedProductSheet>()) } answers {
            val callback = secondArg<(InputStream) -> LoadedProductSheet>()
            callback(ByteArrayInputStream(byteArrayOf()))
        }
        every {
            xlsxReader.readSheetsFromInputStream(
                inputStream = any(),
                readStoredResultWhenFormulaFails = readStoredResultWhenFormulaFails,
                keepFormulaText = readStoredResultWhenFormulaFails,
            )
        } returns
            ReadResult.FileError(XlsxError(englishMessage = "bad file", localizedMessage = "bad file"))

        val result = loader.load(documentToken, localeKey, importType, readStoredResultWhenFormulaFails)

        assertThat((result as LoadedProductSheet.NotAFaireTemplate).reason).isEqualTo(NotAFaireTemplateReason.FILE_ERROR)
    }

    @Test
    fun `returns NotAFaireTemplate when read result is FileError`() {
        every { internalDocumentClient.getFileNamesByTokens(listOf(documentToken)) } returns mapOf(documentToken to "test.xlsx")
        every { s3Client.getDocument(any(), any<(InputStream) -> LoadedProductSheet>()) } answers {
            val callback = secondArg<(InputStream) -> LoadedProductSheet>()
            callback(ByteArrayInputStream(byteArrayOf()))
        }
        every { xlsxReader.readSheetsFromInputStream(any(), false) } returns
            ReadResult.FileError(XlsxError(englishMessage = "bad file", localizedMessage = "bad file"))

        val result = loader.load(documentToken, localeKey, importType, readStoredResultWhenFormulaFails = false)

        assertThat(result).isInstanceOf(LoadedProductSheet.NotAFaireTemplate::class.java)
        assertThat((result as LoadedProductSheet.NotAFaireTemplate).reason)
            .isEqualTo(NotAFaireTemplateReason.FILE_ERROR)
    }

    @Test
    fun `returns NotAFaireTemplate when Products sheet is missing`() {
        every { internalDocumentClient.getFileNamesByTokens(listOf(documentToken)) } returns mapOf(documentToken to "test.xlsx")
        every { s3Client.getDocument(any(), any<(InputStream) -> LoadedProductSheet>()) } answers {
            val callback = secondArg<(InputStream) -> LoadedProductSheet>()
            callback(ByteArrayInputStream(byteArrayOf()))
        }
        every { xlsxReader.readSheetsFromInputStream(any(), false) } returns
            ReadResult.Success(listOf(SheetResult.Success(UnvalidatedSheet("Other", listOf()))))
        every { bulkUploaderLocalizedStrings.getProducts(localeKey) } returns "Products"

        val result = loader.load(documentToken, localeKey, importType, readStoredResultWhenFormulaFails = false)

        assertThat(result).isInstanceOf(LoadedProductSheet.NotAFaireTemplate::class.java)
        assertThat((result as LoadedProductSheet.NotAFaireTemplate).reason)
            .isEqualTo(NotAFaireTemplateReason.MISSING_PRODUCTS_SHEET)
    }

    @Test
    fun `returns NotAFaireTemplate with the cell error when Products sheet has an unreadable cell`() {
        val cellErrorMessage = "We couldn’t read the value in cell C5."
        val localizedCellErrorMessage = "Nous n’avons pas pu lire la valeur de la cellule C5."
        every { internalDocumentClient.getFileNamesByTokens(listOf(documentToken)) } returns mapOf(documentToken to "test.xlsx")
        every { s3Client.getDocument(any(), any<(InputStream) -> LoadedProductSheet>()) } answers {
            val callback = secondArg<(InputStream) -> LoadedProductSheet>()
            callback(ByteArrayInputStream(byteArrayOf()))
        }
        every { xlsxReader.readSheetsFromInputStream(any(), false) } returns ReadResult.Success(
            listOf(
                SheetResult.Error(
                    sheetName = "Products",
                    error = XlsxError(englishMessage = cellErrorMessage, localizedMessage = localizedCellErrorMessage),
                ),
            ),
        )
        every { bulkUploaderLocalizedStrings.getProducts(localeKey) } returns "Products"

        val result = loader.load(documentToken, localeKey, importType, readStoredResultWhenFormulaFails = false)

        assertThat(result).isEqualTo(
            LoadedProductSheet.NotAFaireTemplate(
                reason = NotAFaireTemplateReason.SHEET_ERROR,
                validationErrorMessage = cellErrorMessage,
                localizedErrorMessage = localizedCellErrorMessage,
            ),
        )
    }

    @Test
    fun `returns Success when sheet loads and validates successfully`() {
        val expectedIdentifierRow = UnvalidatedRow(
            rowNumber = 1,
            cells = listOf(UnvalidatedCell(columnIndex = 0, type = CellType.String, value = "product_name")),
        )
        val productSheet = UnvalidatedSheet(
            "Products",
            listOf(
                expectedIdentifierRow,
                UnvalidatedRow(
                    rowNumber = 2,
                    cells = listOf(UnvalidatedCell(0, CellType.String, "Test Product")),
                ),
            ),
        )

        every { internalDocumentClient.getFileNamesByTokens(listOf(documentToken)) } returns mapOf(documentToken to "test.xlsx")
        every { s3Client.getDocument(any(), any<(InputStream) -> LoadedProductSheet>()) } answers {
            val callback = secondArg<(InputStream) -> LoadedProductSheet>()
            callback(ByteArrayInputStream(byteArrayOf()))
        }
        every { xlsxReader.readSheetsFromInputStream(any(), false) } returns
            ReadResult.Success(listOf(SheetResult.Success(productSheet)))
        every { bulkUploaderLocalizedStrings.getProducts(localeKey) } returns "Products"
        every { productSheetExtractor.extractIdentifierRow(productSheet, importType) } returns
            ProductSheetExtractor.ExtractionResult.Success(expectedIdentifierRow)
        every {
            fileLevelValidator.validateColumns(
                importType = importType,
                productSheet = productSheet,
                identifierRow = expectedIdentifierRow,
            )
        } returns (FileLevelValidator.ValidateResult.Success(productSheet, null) to 0)

        val result = loader.load(documentToken, localeKey, importType, readStoredResultWhenFormulaFails = false)

        val success = result as LoadedProductSheet.Success
        assertThat(success.sheet).isEqualTo(productSheet)
        assertThat(success.identifierRow).isEqualTo(expectedIdentifierRow)
    }

    @Test
    fun `reads the image URL out of an image formula before validating the sheet`() {
        val identifierRow = UnvalidatedRow(
            rowNumber = 1,
            cells = listOf(UnvalidatedCell(columnIndex = 0, type = CellType.String, value = "product_images")),
        )
        val imageFormula = "IMAGE(\"https://cdn.example.com/a.jpg\")"
        val readSheet = UnvalidatedSheet(
            "Products",
            listOf(
                identifierRow,
                UnvalidatedRow(
                    rowNumber = 2,
                    cells = listOf(UnvalidatedCell(0, CellType.String, "", formula = imageFormula)),
                ),
            ),
        )
        givenReadSheetWithFormulas(readSheet, identifierRow)
        every {
            fileLevelValidator.validateColumns(importType = importType, productSheet = any(), identifierRow = identifierRow)
        } answers { FileLevelValidator.ValidateResult.Success(secondArg(), null) to 0 }

        val result = loader.load(documentToken, localeKey, importType, readStoredResultWhenFormulaFails = true)

        assertThat((result as LoadedProductSheet.Success).sheet.rows.map { row -> row.cells.single().value })
            .containsExactly("product_images", "https://cdn.example.com/a.jpg")
    }

    @Test
    fun `returns NotAFaireTemplate when column validation fails`() {
        val identifierRow = UnvalidatedRow(
            rowNumber = 1,
            cells = listOf(UnvalidatedCell(columnIndex = 0, type = CellType.String, value = "product_name")),
        )
        val productSheet = UnvalidatedSheet("Products", listOf(identifierRow))
        val error = BulkImportError(englishMessage = "column error", localizedMessage = "column error")

        every { internalDocumentClient.getFileNamesByTokens(listOf(documentToken)) } returns mapOf(documentToken to "test.xlsx")
        every { s3Client.getDocument(any(), any<(InputStream) -> LoadedProductSheet>()) } answers {
            val callback = secondArg<(InputStream) -> LoadedProductSheet>()
            callback(ByteArrayInputStream(byteArrayOf()))
        }
        every { xlsxReader.readSheetsFromInputStream(any(), false) } returns
            ReadResult.Success(listOf(SheetResult.Success(productSheet)))
        every { bulkUploaderLocalizedStrings.getProducts(localeKey) } returns "Products"
        every { productSheetExtractor.extractIdentifierRow(productSheet, importType) } returns
            ProductSheetExtractor.ExtractionResult.Success(identifierRow)
        every {
            fileLevelValidator.validateColumns(
                importType = importType,
                productSheet = productSheet,
                identifierRow = identifierRow,
            )
        } returns (FileLevelValidator.ValidateResult.Error(error) to -1)

        val result = loader.load(documentToken, localeKey, importType, readStoredResultWhenFormulaFails = false)

        assertThat(result).isEqualTo(
            LoadedProductSheet.NotAFaireTemplate(
                reason = NotAFaireTemplateReason.COLUMN_VALIDATION_ERROR,
                validationErrorMessage = "column error",
            ),
        )
    }

    private fun givenReadSheetWithFormulas(readSheet: UnvalidatedSheet, identifierRow: UnvalidatedRow) {
        every { internalDocumentClient.getFileNamesByTokens(listOf(documentToken)) } returns mapOf(documentToken to "test.xlsx")
        every { s3Client.getDocument(any(), any<(InputStream) -> LoadedProductSheet>()) } answers {
            val callback = secondArg<(InputStream) -> LoadedProductSheet>()
            callback(ByteArrayInputStream(byteArrayOf()))
        }
        every {
            xlsxReader.readSheetsFromInputStream(inputStream = any(), readStoredResultWhenFormulaFails = true, keepFormulaText = true)
        } returns ReadResult.Success(listOf(SheetResult.Success(readSheet)))
        every { bulkUploaderLocalizedStrings.getProducts(localeKey) } returns "Products"
        every { productSheetExtractor.extractIdentifierRow(readSheet, importType) } returns
            ProductSheetExtractor.ExtractionResult.Success(identifierRow)
    }
}
