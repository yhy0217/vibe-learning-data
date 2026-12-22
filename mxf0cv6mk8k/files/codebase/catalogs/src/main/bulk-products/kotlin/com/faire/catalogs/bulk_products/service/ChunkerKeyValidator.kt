package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.RowChunk
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.getDuplicateItems
import com.faire.common.toTokenOrNull
import com.faire.localization.StringTranslator
import com.faire.xlsx.cells.Cell
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ChunkerKeyValidator @Inject constructor(private val stringTranslator: StringTranslator) {
    /**
     * Resturns a Result object with `chunksWithErrors` for chunks sharing the same normalized key and
     * `chunksWithoutErrors` for non duplicated chunks with keys maintaining original order.
     */
    fun <C : Cell<V>, V> deduplicate(
        rowChunks: List<RowChunk<C, V>>,
        findDeletedProductTokens: (Set<Token<PRODUCT>>) -> Set<Token<PRODUCT>> = { setOf() },
    ): Result<C, V> {
        // Chunks without any valid keys will be handled in the second layer job for now
        val duplicatedChunkKeys = rowChunks.mapNotNull { it.key }.getDuplicateItems()
        val splitProductTokens = rowChunks
            .filter { it.key in duplicatedChunkKeys }
            .mapNotNullTo(mutableSetOf()) { productTokenOf(it) }
        val deletedProductTokens = if (splitProductTokens.isEmpty()) setOf() else findDeletedProductTokens(splitProductTokens)

        val validKeyChunks = mutableListOf<RowChunk<C, V>>()
        val chunksWithErrors = mutableListOf<Pair<RowChunk<C, V>, BulkImportError>>()

        for (rowChunk in rowChunks) {
            if (rowChunk.key in duplicatedChunkKeys) {
                chunksWithErrors.add(Pair(rowChunk, splitChunkError(rowChunk, deletedProductTokens)))
                continue
            }

            validKeyChunks.add(rowChunk)
        }

        return Result(validKeyChunks = validKeyChunks, chunksWithErrors = chunksWithErrors)
    }

    private fun splitChunkError(rowChunk: RowChunk<*, *>, deletedProductTokens: Set<Token<PRODUCT>>): BulkImportError {
        val isDeletedProduct = productTokenOf(rowChunk) in deletedProductTokens
        return if (isDeletedProduct) {
            stringTranslator.getError(
                "xlsx_bulk_uploader.error.deleted_product_edit",
                rowChunk.productName?.ifBlank { null } ?: rowChunk.keyDisplayName,
            )
        } else {
            stringTranslator.getError("xlsx_bulk_uploader.error.non_contiguous_rows", rowChunk.keyDisplayName)
        }
    }

    private fun productTokenOf(rowChunk: RowChunk<*, *>): Token<PRODUCT>? =
        rowChunk.productToken?.lowercase()?.toTokenOrNull<PRODUCT>()

    class Result<C : Cell<V>, V>(
        val validKeyChunks: List<RowChunk<C, V>>,
        val chunksWithErrors: List<Pair<RowChunk<C, V>, BulkImportError>>,
    )
}
