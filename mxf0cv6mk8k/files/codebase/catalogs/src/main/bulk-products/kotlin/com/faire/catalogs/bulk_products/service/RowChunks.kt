package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.ChunkMetadata
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.xlsx.cells.Cell
import com.faire.xlsx.cells.ReadableCell
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.ReadableRow
import com.faire.xlsx.rows.Row
import com.faire.xlsx.rows.UnvalidatedRow

internal sealed class RowChunk<C : Cell<out V>, out V>(
    open val key: String?,
    open val keyDisplayName: String,
    open val rows: List<Row<C, V>>,
    open val productToken: String?,
    open val productName: String?,
) : Iterable<Row<C, V>> by rows {
    fun toMetadata(): ChunkMetadata {
        return ChunkMetadata(
            chunkKey = this.keyDisplayName,
            rowNumbers = this.rows.map { it.rowNumber },
        )
    }

    fun getKeyForBatchOperationItem(): String {
        return this.toMetadata().getKeyForBatchOperationItem()
    }
}

internal class ValidatedRowChunk(
    override val key: String?,
    override val keyDisplayName: String,
    override val rows: List<ReadableRow<ProductOrOptionData>>,
    override val productToken: String? = null,
    override val productName: String? = null,
) : RowChunk<ReadableCell<ProductOrOptionData, out Any?>, Any?>(key, keyDisplayName, rows, productToken, productName)

internal class UnvalidatedRowChunk(
    override val key: String?,
    override val keyDisplayName: String,
    override val rows: List<UnvalidatedRow>,
    override val productToken: String? = null,
    override val productName: String? = null,
) : RowChunk<UnvalidatedCell, String>(key, keyDisplayName, rows, productToken, productName)
