package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.BulkImportColumns
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.TemplateInstructionRowRecognizer
import com.faire.catalogs.bulk_products.service.ColumnSetGeneratorProvider
import com.faire.catalogs.bulk_products.service.ReservedColumnResolver
import com.faire.catalogs.bulk_products.service.SheetParser
import com.faire.catalogs.bulk_products.service.UnvalidatedRowChunk
import com.faire.catalogs.bulk_products.service.ValidatedRowChunk
import com.faire.proto.data.BulkProductImportRun
import com.faire.xlsx.cells.ReadableCell
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.result.XlsxResult
import com.faire.xlsx.rows.ReadableRow
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.ReadableSheet
import com.faire.xlsx.sheets.UnvalidatedSheet
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BulkProductsSheetProductChunker @Inject constructor(
    private val columnSetGeneratorProvider: ColumnSetGeneratorProvider,
    private val keyColumnProvider: KeyColumnProvider,
) {
    fun getRowChunksFromSheet(
        productSheet: ReadableSheet<ProductOrOptionData>,
        identifierRow: UnvalidatedRow,
    ): List<ValidatedRowChunk> {
        val rows = productSheet.rows
        if (rows.isEmpty()) {
            return listOf()
        }

        val chunks = mutableListOf<ValidatedRowChunk>()
        val keyColumnIndices = getKeyColumnIndices(identifierRow)
        var currKey = determineRowChunkKey(rows.first(), keyColumnIndices)
        var currChunk = mutableListOf<ReadableRow<ProductOrOptionData>>()
        for (row in rows) {
            val rowChunkKey = determineRowChunkKey(row, keyColumnIndices)
            // If the key is the same keep adding to the current chunk
            if (belongToSameChunk(currKey, rowChunkKey)) {
                currChunk.add(row)
            } else {
                // Otherwise start a new chunk
                chunks.add(ValidatedRowChunk(key = currKey.key(), keyDisplayName = currKey.displayName(), rows = currChunk))
                currChunk = mutableListOf(row)
                currKey = rowChunkKey
            }
        }

        if (currChunk.isNotEmpty()) {
            chunks.add(ValidatedRowChunk(key = currKey.key(), keyDisplayName = currKey.displayName(), rows = currChunk))
        }

        return chunks
    }

    fun getRowChunksFromSheet(
        importType: BulkProductImportRun.ImportType,
        productSheet: UnvalidatedSheet,
        identifierRow: UnvalidatedRow,
    ): List<UnvalidatedRowChunk> {
        val rowsBelowIdentifierRow = productSheet.rows.filter { it.rowNumber > identifierRow.rowNumber }

        val columnIdentifiers = identifierRow.cells.map { it.value }
        val columnDefinitions = columnSetGeneratorProvider.get(importType).generateForImporting(columnIdentifiers)
        val columns = BulkImportColumns(columnDefinitions)

        val chunks = mutableListOf<UnvalidatedRowChunk>()
        val keyColumnIndices = getKeyColumnIndices(identifierRow)
        val reservedColumnIndices = ReservedColumnResolver.reservedColumnIndices(identifierRow)

        var isFirstChunk = true
        var currChunkKey: ChunkKey? = null
        var currChunk = mutableListOf<UnvalidatedRow>()

        for (unvalidatedRow in rowsBelowIdentifierRow) {
            // skip blank rows
            if (ReservedColumnResolver.isBlankOutsideReservedColumns(unvalidatedRow, reservedColumnIndices)) continue

            // Template instructions must not split variants of the same product into separate chunks.
            if (TemplateInstructionRowRecognizer.isInstructionRow(unvalidatedRow, reservedColumnIndices)) continue

            val rowChunkKey = determineRowChunkKey(
                unvalidatedRow,
                keyColumnIndices,
                columns,
            )

            // set the current key to rowChunkKey if this is the first row
            if (currChunkKey == null) currChunkKey = rowChunkKey

            // If the key is the same keep adding to the current chunk
            if (isFirstChunk || belongToSameChunk(currChunkKey, rowChunkKey)) {
                currChunk.add(unvalidatedRow)
            } else {
                // Otherwise start a new chunk
                chunks.add(
                    UnvalidatedRowChunk(
                        key = currChunkKey.key(),
                        keyDisplayName = currChunkKey.displayName(),
                        rows = currChunk,
                        productToken = currChunkKey.productToken,
                        productName = currChunkKey.productName,
                    ),
                )
                currChunk = mutableListOf(unvalidatedRow)
                currChunkKey = rowChunkKey
            }

            isFirstChunk = false
        }

        if (currChunk.isNotEmpty()) {
            chunks.add(
                UnvalidatedRowChunk(
                    key = currChunkKey!!.key(),
                    keyDisplayName = currChunkKey.displayName(),
                    rows = currChunk,
                    productToken = currChunkKey.productToken,
                    productName = currChunkKey.productName,
                ),
            )
        }

        return chunks
    }

    private fun belongToSameChunk(chunkKey: ChunkKey, otherChunkKey: ChunkKey): Boolean {
        // rows without valid keys are chunked separately
        return chunkKey.key() != null && chunkKey.key().equals(otherChunkKey.key(), ignoreCase = true)
    }

    private fun determineRowChunkKey(
        spreadsheetRow: ReadableRow<ProductOrOptionData>,
        keyColumnIndices: KeyColumnIndices,
    ): ChunkKey {
        //  Cell indexes are not guaranteed to be contiguous, rows are not guaranteed to have equal number of cells
        val cellsByColumnIndex = spreadsheetRow.cells.associateBy { it.columnIndex }

        return ChunkKey(
            productToken = getCellValueOrDefault(cellsByColumnIndex, keyColumnIndices.productTokenIndex, ""),
            productName = getCellValueOrDefault(cellsByColumnIndex, keyColumnIndices.productNameIndex, ""),
            // Null values for preorderable is treated as false because that is the default value for preorderable column.
            preorderable = false,
        )
    }

    private fun determineRowChunkKey(
        spreadsheetRow: UnvalidatedRow,
        keyColumnIndices: KeyColumnIndices,
        columns: BulkImportColumns<ProductOrOptionData>,
    ): ChunkKey {
        //  Cell indexes are not guaranteed to be contiguous, rows are not guaranteed to have equal number of cells
        val cellsByColumnIndex = spreadsheetRow.cells.associateBy { it.columnIndex }

        return ChunkKey(
            productToken = parseKeyCell(columns, cellsByColumnIndex, keyColumnIndices.productTokenIndex),
            productName = parseKeyCell(columns, cellsByColumnIndex, keyColumnIndices.productNameIndex),
            preorderable = false,
        )
    }

    private fun getKeyColumnIndices(identifierRow: UnvalidatedRow): KeyColumnIndices {
        val columnIdentifiers = identifierRow.cells.map { it.value }

        val keyProductNameIdentifier = keyColumnProvider.get()
        val keyFallbackProductNameIdentifier = keyColumnProvider.getFallback()
        val validIdentifiers = setOf(keyProductNameIdentifier.value, keyFallbackProductNameIdentifier.value)

        val productNameIndex = columnIdentifiers.indexOfFirst { it in validIdentifiers }
        val productTokenIndex = columnIdentifiers.indexOfFirst { it == ProductColumnIdentifier.PRODUCT_TOKEN.value }
        val preorderableIndex = columnIdentifiers.indexOfFirst { it == ProductColumnIdentifier.PREORDERABLE.value }

        return KeyColumnIndices(
            productTokenIndex = productTokenIndex,
            productNameIndex = productNameIndex,
            preorderableIndex = preorderableIndex,
        )
    }

    private fun <T> getCellValueOrDefault(
        cells: Map<Int, ReadableCell<ProductOrOptionData, out Any?>>,
        index: Int,
        default: T,
    ): T {
        if (index < 0 || index !in cells) return default

        return cells.getValue(index).value as? T ?: default
    }

    private fun parseKeyCell(
        columns: BulkImportColumns<ProductOrOptionData>,
        cells: Map<Int, UnvalidatedCell>,
        index: Int,
    ): String? {
        val value = columns.valueAt(index, cells) ?: return null
        val columnDefinition = columns.primaryDefinitions.single { it.columnIndex == index }

        // Try to parse the cell
        return when (val result = SheetParser.parseCellValue(value, columnDefinition)) {
            is XlsxResult.Success -> result.value.value as? String
            is XlsxResult.Failure -> null
        }
    }

    private class KeyColumnIndices(val productTokenIndex: Int, val productNameIndex: Int, val preorderableIndex: Int)

    private class ChunkKey(
        val productToken: String?,
        val productName: String?,
        val preorderable: Boolean?,
    ) {
        fun key(): String? {
            if (isInvalid()) return null

            if (!productToken.isNullOrBlank()) return productToken.lowercase()

            // at this point we know that this chunkKey correspond to new product since the
            // product token is blank. We therefore use a combination of product name and preorderable
            // since products with the same name but different preorderable status are treated as different products.
            // Null values for preorderable is treated as false because that is the default value for preorderable column.
            val normalizedPreorderable = preorderable ?: false
            return "${productName!!.lowercase()}::$normalizedPreorderable"
        }

        fun displayName(): String {
            if (isInvalid()) return ""
            return if (!productToken.isNullOrBlank()) productToken else productName!!
        }

        private fun isInvalid(): Boolean {
            return productToken.isNullOrBlank() && productName.isNullOrBlank()
        }
    }
}
