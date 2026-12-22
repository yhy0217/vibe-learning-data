package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.BrandBulkProductsImportJobHandler
import com.faire.catalogs.bulk_products.images.ImageFormulaCellResolver
import com.faire.common.Token
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.documents.InternalDocumentClient
import com.faire.localization.LocaleKey
import com.faire.proto.data.BulkProductImportRun
import com.faire.xlsx.readers.ReadResult
import com.faire.xlsx.readers.SheetResult
import com.faire.xlsx.readers.XlsxReader
import com.faire.xlsx.result.XlsxError
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.io.InputStream

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

@Singleton
internal class DocumentSheetLoader @Inject constructor(
    private val s3Client: S3Client,
    private val internalDocumentClient: InternalDocumentClient,
    private val xlsxReader: XlsxReader,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    private val productSheetExtractor: ProductSheetExtractor,
    private val fileLevelValidator: FileLevelValidator,
) {
    /**
     * Reads the document the way [BrandBulkProductsImportJobHandler] will, so the upload page only offers a Faire
     * template import for a file the import job can read. [readStoredResultWhenFormulaFails] must match the value the
     * import job passes for the same brand, which also decides whether formula text is kept, or the two disagree about
     * files with formulas POI can't evaluate and image cells that hold a formula.
     */
    fun load(
        documentToken: Token<DOCUMENT>,
        localeKey: LocaleKey,
        importType: BulkProductImportRun.ImportType,
        readStoredResultWhenFormulaFails: Boolean,
    ): LoadedProductSheet {
        val s3FileName = internalDocumentClient.getFileNamesByTokens(listOf(documentToken))[documentToken]

        if (s3FileName.isNullOrBlank()) {
            return LoadedProductSheet.MissingDocument
        }

        val result = s3Client.getDocument(s3FileName) { inputStream ->
            loadFromInputStream(inputStream, localeKey, importType, readStoredResultWhenFormulaFails)
        }

        return result ?: LoadedProductSheet.MissingDocument
    }

    private fun loadFromInputStream(
        inputStream: InputStream,
        localeKey: LocaleKey,
        importType: BulkProductImportRun.ImportType,
        readStoredResultWhenFormulaFails: Boolean,
    ): LoadedProductSheet {
        val readResult = try {
            inputStream.use { stream ->
                xlsxReader.readSheetsFromInputStream(
                    inputStream = stream,
                    readStoredResultWhenFormulaFails = readStoredResultWhenFormulaFails,
                    keepFormulaText = readStoredResultWhenFormulaFails,
                )
            }
        } catch (e: Exception) {
            logger.warn("Failed to read XLSX input stream", mapOf(), e)
            return LoadedProductSheet.ReadFailure
        }

        val sheetResults = when (readResult) {
            is ReadResult.Success -> readResult.sheetResults
            is ReadResult.FileError -> return LoadedProductSheet.NotAFaireTemplate(NotAFaireTemplateReason.FILE_ERROR)
        }

        val productSheetName = bulkUploaderLocalizedStrings.getProducts(localeKey)
        val productSheetResult = sheetResults.firstOrNull { it.sheetName.equals(productSheetName, ignoreCase = true) }
            ?: return LoadedProductSheet.NotAFaireTemplate(
                reason = NotAFaireTemplateReason.MISSING_PRODUCTS_SHEET,
                validationErrorMessage = "Expected sheet \"$productSheetName\", found: " +
                    sheetResults.joinToString { "\"${it.sheetName}\"" },
            )

        val readProductSheet = when (productSheetResult) {
            is SheetResult.Success -> productSheetResult.sheet
            is SheetResult.Error -> return sheetError(productSheetResult.error)
        }

        val extraction = try {
            productSheetExtractor.extractIdentifierRow(readProductSheet, importType)
        } catch (e: Exception) {
            logger.warn("Failed to extract identifier row", mapOf(), e)
            return LoadedProductSheet.NotAFaireTemplate(NotAFaireTemplateReason.IDENTIFIER_EXTRACTION_EXCEPTION)
        }
        val extractedIdentifierRow = (extraction as? ProductSheetExtractor.ExtractionResult.Success)?.value
        val resolution = ImageFormulaCellResolver.resolve(readProductSheet, extractedIdentifierRow)
        val unvalidatedProductSheet = when (resolution) {
            is ImageFormulaCellResolver.Result.Success -> resolution.sheet
            is ImageFormulaCellResolver.Result.Error -> return sheetError(resolution.error)
        }
        val identifierRow = when (extraction) {
            is ProductSheetExtractor.ExtractionResult.Success -> extraction.value
            is ProductSheetExtractor.ExtractionResult.Error ->
                return LoadedProductSheet.NotAFaireTemplate(
                    reason = NotAFaireTemplateReason.MISSING_IDENTIFIER_ROW,
                    validationErrorMessage = extraction.error.englishMessage,
                )
        }

        val (columnValidationResult, _) = try {
            fileLevelValidator.validateColumns(
                importType = importType,
                productSheet = unvalidatedProductSheet,
                identifierRow = identifierRow,
            )
        } catch (e: Exception) {
            logger.warn("Failed to validate columns", mapOf(), e)
            return LoadedProductSheet.NotAFaireTemplate(NotAFaireTemplateReason.COLUMN_VALIDATION_EXCEPTION)
        }

        return when (columnValidationResult) {
            is FileLevelValidator.ValidateResult.Error -> LoadedProductSheet.NotAFaireTemplate(
                reason = NotAFaireTemplateReason.COLUMN_VALIDATION_ERROR,
                validationErrorMessage = columnValidationResult.error.englishMessage,
            )
            is FileLevelValidator.ValidateResult.Success -> LoadedProductSheet.Success(
                sheet = unvalidatedProductSheet,
                identifierRow = identifierRow,
            )
        }
    }

    private fun sheetError(error: XlsxError): LoadedProductSheet.NotAFaireTemplate {
        return LoadedProductSheet.NotAFaireTemplate(
            reason = NotAFaireTemplateReason.SHEET_ERROR,
            validationErrorMessage = error.englishMessage,
            localizedErrorMessage = error.localizedMessage,
        )
    }
}

internal sealed interface LoadedProductSheet {
    data class Success(
        val sheet: UnvalidatedSheet,
        val identifierRow: UnvalidatedRow,
    ) : LoadedProductSheet

    data object ReadFailure : LoadedProductSheet
    data class NotAFaireTemplate(
        val reason: NotAFaireTemplateReason,
        val validationErrorMessage: String? = null,
        val localizedErrorMessage: String? = null,
    ) : LoadedProductSheet
    data object MissingDocument : LoadedProductSheet
}

internal enum class NotAFaireTemplateReason {
    FILE_ERROR,
    MISSING_PRODUCTS_SHEET,
    SHEET_ERROR,
    IDENTIFIER_EXTRACTION_EXCEPTION,
    MISSING_IDENTIFIER_ROW,
    COLUMN_VALIDATION_EXCEPTION,
    COLUMN_VALIDATION_ERROR,
}
