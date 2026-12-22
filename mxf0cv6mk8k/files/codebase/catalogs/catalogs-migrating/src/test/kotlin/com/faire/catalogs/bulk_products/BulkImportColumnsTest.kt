package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.columns.ReadOnlyStringColumn
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PRIMARY_NAME = "Mug"
private const val SECONDARY_NAME = "Cup"
private const val NAME_INDEX = 0
private const val DESCRIPTION_INDEX = 1
private const val REPEATED_NAME_INDEX = 2

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportColumnsTest {
    private val columns = BulkImportColumns(
        listOf(
            column(NAME_INDEX, PRODUCT_NAME_ENGLISH),
            column(DESCRIPTION_INDEX, PRODUCT_DESCRIPTION_ENGLISH),
            column(REPEATED_NAME_INDEX, PRODUCT_NAME_ENGLISH),
        ),
    )

    @Test
    fun `keeps the first nonblank value at the primary column index`() {
        val cells = cells(NAME_INDEX to PRIMARY_NAME, REPEATED_NAME_INDEX to SECONDARY_NAME)

        assertThat(columns.primaryDefinitions.map { it.columnIndex }).containsExactly(NAME_INDEX, DESCRIPTION_INDEX)
        assertThat(columns.valueAt(NAME_INDEX, cells)).isEqualTo(PRIMARY_NAME)
    }

    @Test
    fun `uses a later value if the primary cell is missing`() {
        assertThat(columns.valueAt(NAME_INDEX, cells(REPEATED_NAME_INDEX to SECONDARY_NAME))).isEqualTo(SECONDARY_NAME)
    }

    @Test
    fun `preserves a blank when no duplicate or unique cell is filled`() {
        val cells = cells(NAME_INDEX to "", DESCRIPTION_INDEX to "", REPEATED_NAME_INDEX to " ")

        assertThat(columns.valueAt(NAME_INDEX, cells)).isEmpty()
        assertThat(columns.valueAt(DESCRIPTION_INDEX, cells)).isEmpty()
        assertThat(columns.valueAt(DESCRIPTION_INDEX, mapOf())).isNull()
    }

    private fun column(index: Int, identifier: ProductColumnIdentifier): ReadOnlyStringColumn<Unit> {
        return ReadOnlyStringColumn(
            columnIndex = index,
            displayName = identifier.value,
            identifier = identifier,
            writeFunction = { null },
        )
    }

    private fun cells(vararg values: Pair<Int, String>): Map<Int, UnvalidatedCell> {
        return values.associate { (index, value) -> index to UnvalidatedCell(index, CellType.String, value) }
    }
}
