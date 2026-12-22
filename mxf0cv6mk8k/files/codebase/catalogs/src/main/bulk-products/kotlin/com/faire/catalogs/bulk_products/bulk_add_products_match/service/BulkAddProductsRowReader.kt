@file:TagProductArea(ProductArea.CORE_COLLECTIONS)

package com.faire.catalogs.bulk_products.bulk_add_products_match.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_ROWS
import com.faire.catalogs.bulk_products.TemplateInstructionRowRecognizer
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsColumnIdentifier
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddSheetBuilder
import com.faire.catalogs.bulk_products.service.BulkUploaderSheetNames
import com.faire.catalogs.bulk_products.service.ReservedColumnResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.MatchProductBasedCollectionBulkAddResponse.IdentifierType
import com.faire.settings.LocalizationSetting
import com.faire.settings.Settings
import com.faire.xlsx.readers.ReadResult
import com.faire.xlsx.readers.SheetResult
import com.faire.xlsx.readers.XlsxReader
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.io.InputStream

private val TEMPLATE_COLUMN_IDENTIFIERS = setOf(
    CollectionBulkAddProductsColumnIdentifier.SKU.value,
    CollectionBulkAddProductsColumnIdentifier.PRODUCT_NAME.value,
)
private const val SKU_HEADER_FRAGMENT = "sku"
private const val SKU_HEADER_KEY = "xlsx_bulk_uploader.sku_header"
private const val PRODUCT_NAME_HEADER_KEY = "product_based_collections.bulk_add_products_export.columns.product_name_header"
private val EXTRA_SKU_HEADERS = setOf("Artikelnummer", "Art.-Nr.")

/**
 * A SKU or product name to match. [identifierType] is null for a pasted value, which is tried as a SKU first and then
 * as a product name. [sku] and [productName] are the cells of an uploaded file row, and are null for a pasted value.
 */
internal data class BulkAddRow(
    val identifier: String,
    val identifierType: IdentifierType?,
    val sku: String? = null,
    val productName: String? = null,
)

/**
 * Reads the rows to match from the Template sheet of an uploaded xlsx file or from pasted values.
 */
@Singleton
internal class BulkAddProductsRowReader @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val xlsxReader: XlsxReader,
    private val settings: Settings,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val sheetBuilder: CollectionBulkAddSheetBuilder,
    private val sheetNames: BulkUploaderSheetNames,
) {
    /**
     * Reads one sheet: the Template sheet, found by its name in the brand's catalog locale ignoring case, or the first
     * sheet when there is none. A file with the Instructions sheet but no Template sheet is rejected. Finds the SKU and
     * Product name columns by the hidden row of [CollectionBulkAddProductsColumnIdentifier] values under the Template
     * headers, or else by the SKU or Product name headers in the first row, and reads the rows below it. A column
     * missing from the identifier row is found by its header in that row. A SKU header contains "sku", is Artikelnummer
     * or Art.-Nr., or is the SKU header of the download in a supported locale, and a Product name header is the Product
     * name header of the download in a supported locale, all trimmed and ignoring case. Recognized template instruction
     * rows are skipped even when sorting moves them below that row. Each row uses its SKU cell, or its name cell when
     * the SKU cell is empty. Rows with neither are skipped, and a sheet with only skipped rows is rejected.
     */
    fun readFile(brandToken: Token<BRAND>, inputStream: InputStream): List<BulkAddRow> {
        val sheet = readSheet(brandToken, inputStream)
            ?: throw badRequest(stringTranslator.get("product_based_collections.bulk_add.errors.missing_columns"))
        val sheetRows = sheet.rows
        val headers = buildHeaders()
        val columns = findColumnsByIdentifiers(sheetRows, headers)
            ?: findColumnsByHeaders(sheetRows, headers)
            ?: throw badRequest(stringTranslator.get("product_based_collections.bulk_add.errors.missing_columns"))
        val reservedColumnIndices = ReservedColumnResolver.reservedColumnIndices(sheetRows.first { it.rowNumber == columns.rowNumber })

        val rows = mutableListOf<BulkAddRow>()
        for (sheetRow in sheetRows.filter { it.rowNumber > columns.rowNumber }) {
            // Sorting can move template instructions below the hidden identifier row.
            if (TemplateInstructionRowRecognizer.isInstructionRow(sheetRow, reservedColumnIndices)) continue

            val row = sheetRow.toRow(columns.skuIndex, columns.nameIndex) ?: continue
            rows.add(row)
            requireRowLimit(rows.size)
        }
        if (rows.isEmpty()) {
            throw badRequest(stringTranslator.get("product_based_collections.bulk_add_match.errors.no_product_rows", sheet.name))
        }
        return rows
    }

    fun readPastedIdentifiers(identifiers: List<String>): List<BulkAddRow> {
        val rows = identifiers.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { BulkAddRow(identifier = it, identifierType = null) }
            .toList()
        requireRowLimit(rows.size)
        return rows
    }

    private fun requireRowLimit(rowCount: Int) {
        val maxRows = settings.get(COLLECTION_BULK_ADD_PRODUCTS_FILE_MAX_ROWS)
        requireRequest(rowCount <= maxRows) {
            stringTranslator.get(
                "product_based_collections.bulk_add.errors.too_many_rows",
                mapOf("maximumRowsNumber" to maxRows),
            )
        }
    }

    private fun readSheet(brandToken: Token<BRAND>, inputStream: InputStream): UnvalidatedSheet? {
        val sheetResults = when (val readResult = xlsxReader.readSheetsFromInputStream(inputStream)) {
            is ReadResult.FileError -> throw badRequest(readResult.error.localizedMessage)
            is ReadResult.Success -> readResult.sheetResults
        }
        val localeKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken)
        val templateSheetName = sheetBuilder.templateSheetName(localeKey)
        val templateSheetResult = sheetResults.firstOrNull { it.sheetName.equals(templateSheetName, ignoreCase = true) }
        if (templateSheetResult == null && sheetResults.any { it.sheetName.equals(sheetNames.instructions(), ignoreCase = true) }) {
            throw badRequest(stringTranslator.get("product_based_collections.bulk_add.errors.missing_template_sheet", templateSheetName))
        }
        return when (val sheetResult = templateSheetResult ?: sheetResults.firstOrNull()) {
            null -> null
            is SheetResult.Error -> throw badRequest(sheetResult.error.localizedMessage)
            is SheetResult.Success -> sheetResult.sheet
        }
    }

    private fun buildHeaders(): BulkAddHeaders {
        val locales = settings.get(LocalizationSetting.SUPPORTED_LOCALES)
        return BulkAddHeaders(
            skuHeaders = (EXTRA_SKU_HEADERS + locales.map { stringTranslator.get(it, SKU_HEADER_KEY) })
                .mapToSet { it.trim().lowercase() },
            productNameHeaders = locales.mapToSet { stringTranslator.get(it, PRODUCT_NAME_HEADER_KEY).trim().lowercase() },
        )
    }

    private fun findColumnsByIdentifiers(sheetRows: List<UnvalidatedRow>, headers: BulkAddHeaders): BulkAddColumns? {
        val identifierRow = sheetRows.firstOrNull { row -> row.cells.any { it.value.trim() in TEMPLATE_COLUMN_IDENTIFIERS } }
            ?: return null
        return BulkAddColumns(
            rowNumber = identifierRow.rowNumber,
            skuIndex = identifierRow.columnIndexOf { it == CollectionBulkAddProductsColumnIdentifier.SKU.value }
                ?: identifierRow.columnIndexOf(headers::isSkuHeader),
            nameIndex = identifierRow.columnIndexOf { it == CollectionBulkAddProductsColumnIdentifier.PRODUCT_NAME.value }
                ?: identifierRow.columnIndexOf(headers::isProductNameHeader),
        )
    }

    private fun findColumnsByHeaders(sheetRows: List<UnvalidatedRow>, headers: BulkAddHeaders): BulkAddColumns? {
        val headerRow = sheetRows.firstOrNull() ?: return null
        val skuIndex = headerRow.columnIndexOf(headers::isSkuHeader)
        val nameIndex = headerRow.columnIndexOf(headers::isProductNameHeader)
        if (skuIndex == null && nameIndex == null) return null
        return BulkAddColumns(rowNumber = headerRow.rowNumber, skuIndex = skuIndex, nameIndex = nameIndex)
    }

    private fun UnvalidatedRow.toRow(skuIndex: Int?, nameIndex: Int?): BulkAddRow? {
        val sku = cellValue(skuIndex)
        val name = cellValue(nameIndex)
        return when {
            sku != null -> BulkAddRow(identifier = sku, identifierType = IdentifierType.SKU, sku = sku, productName = name)
            name != null -> BulkAddRow(identifier = name, identifierType = IdentifierType.PRODUCT_NAME, productName = name)
            else -> null
        }
    }

    private fun UnvalidatedRow.cellValue(columnIndex: Int?): String? {
        if (columnIndex == null) return null
        return cells.firstOrNull { it.columnIndex == columnIndex }?.value?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun UnvalidatedRow.columnIndexOf(matches: (String) -> Boolean): Int? =
        cells.firstOrNull { matches(it.value.trim()) }?.columnIndex
}

private class BulkAddColumns(val rowNumber: Int, val skuIndex: Int?, val nameIndex: Int?)

private class BulkAddHeaders(private val skuHeaders: Set<String>, private val productNameHeaders: Set<String>) {
    fun isSkuHeader(header: String): Boolean =
        header.contains(SKU_HEADER_FRAGMENT, ignoreCase = true) || header.lowercase() in skuHeaders

    fun isProductNameHeader(header: String): Boolean = header.lowercase() in productNameHeaders
}
