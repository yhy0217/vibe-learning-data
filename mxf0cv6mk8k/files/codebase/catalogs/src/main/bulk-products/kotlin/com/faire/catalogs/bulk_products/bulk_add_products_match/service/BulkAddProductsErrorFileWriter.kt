@file:TagProductArea(ProductArea.CORE_COLLECTIONS)

package com.faire.catalogs.bulk_products.bulk_add_products_match.service

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsColumnIdentifier
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddSheetBuilder
import com.faire.catalogs.bulk_products.service.BulkUploaderSheetNames
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.RowError.ErrorType
import com.faire.xlsx.columns.ReadOnlyStringColumn
import com.faire.xlsx.rows.WritableRow
import com.faire.xlsx.sheets.SheetConfiguration
import com.faire.xlsx.sheets.WritableSheet
import com.faire.xlsx.writers.StreamingXlsxWriterAndFormatter
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.Buffer

private const val REASON_COLUMN_WIDTH = 40
private const val ERRORS_SHEET_KEY = "product_based_collections.bulk_add_error_file.sheets.errors"
private val INSTRUCTION_STEP_KEYS = listOf(
    "product_based_collections.bulk_add_error_file.instructions.step_1",
    "product_based_collections.bulk_add_error_file.instructions.step_2",
    "product_based_collections.bulk_add_products_export.instructions.step_3",
)

private class BulkAddProductsErrorFileRow(
    val sku: String?,
    val productName: String?,
    val reason: String,
)

/**
 * Writes the rows that did not match exactly one product as an xlsx workbook with an Instructions sheet, an Errors
 * sheet listing each row's SKU and Product name cells with the reason it was not added, and the empty Template sheet
 * from [CollectionBulkAddSheetBuilder] that the brand fills in and uploads. The Errors sheet has the Template sheet's
 * hidden column identifier row under its headers, so whole columns copied into the Template sheet keep its identifier
 * row.
 */
@Singleton
internal class BulkAddProductsErrorFileWriter @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val sheetBuilder: CollectionBulkAddSheetBuilder,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
) {
    fun write(brandToken: Token<BRAND>, failedRows: List<BulkAddFailedRow>): ByteArray {
        val errorsSheetName = BulkUploaderSheetNames.truncate(stringTranslator.get(ERRORS_SHEET_KEY))
        val templateSheetName = sheetBuilder.templateSheetName(brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken))
        val buffer = Buffer()
        StreamingXlsxWriterAndFormatter.writeSheetsToOutputStream(
            sheets = listOf(
                sheetBuilder.instructionsSheet(
                    stepKeys = INSTRUCTION_STEP_KEYS,
                    sheetNamesByPlaceholder = mapOf("errorsSheet" to errorsSheetName, "templateSheet" to templateSheetName),
                ),
                errorsSheet(errorsSheetName, failedRows.map { it.toErrorFileRow() }),
                sheetBuilder.templateSheet(templateSheetName),
            ),
            outputStream = buffer.outputStream(),
        )
        return buffer.readByteArray()
    }

    private fun errorsSheet(name: String, rows: List<BulkAddProductsErrorFileRow>): WritableSheet {
        val columns = listOf(
            sheetBuilder.skuColumn<BulkAddProductsErrorFileRow>(writeFunction = { it.sku }),
            sheetBuilder.productNameColumn<BulkAddProductsErrorFileRow>(writeFunction = { it.productName }),
            ReadOnlyStringColumn<BulkAddProductsErrorFileRow>(
                columnIndex = 2,
                displayName = stringTranslator.get("product_based_collections.bulk_add_error_file.columns.reason_header"),
                identifier = CollectionBulkAddProductsColumnIdentifier.REASON,
                width = REASON_COLUMN_WIDTH,
                writeFunction = { it.reason },
            ),
        )
        val dataRows = rows.mapIndexed { index, row ->
            WritableRow(rowNumber = index + 3, cells = columns.map { it.write(row) })
        }
        return WritableSheet(
            name = name,
            rows = listOf(sheetBuilder.headerRow(columns), sheetBuilder.identifierRow(columns)) + dataRows,
            configuration = SheetConfiguration(
                numHeaderRows = 2,
                columnDefinitions = columns,
                hiddenRowIndices = listOf(CollectionBulkAddSheetBuilder.COLUMN_IDENTIFIER_ROW_INDEX),
            ),
        )
    }

    private fun BulkAddFailedRow.toErrorFileRow(): BulkAddProductsErrorFileRow {
        return BulkAddProductsErrorFileRow(
            sku = sku,
            productName = productName,
            reason = stringTranslator.get(error.reasonKey()),
        )
    }

    private fun ErrorType.reasonKey(): String = when (this) {
        ErrorType.MATCHED_MULTIPLE_PRODUCTS -> "product_based_collections.bulk_add_error_file.reasons.matched_multiple_products"
        ErrorType.NO_MATCH,
        ErrorType.ERROR_TYPE_UNKNOWN,
        -> "product_based_collections.bulk_add_error_file.reasons.not_found"
    }
}
