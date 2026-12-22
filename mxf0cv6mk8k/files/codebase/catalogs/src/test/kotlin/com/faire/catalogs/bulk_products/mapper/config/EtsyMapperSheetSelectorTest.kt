package com.faire.catalogs.bulk_products.mapper.config

import com.faire.catalogs.bulk_products.mapper.config.service.EtsyMapperSheetSelector
import com.faire.catalogs.bulk_products.mapper.config.service.EtsyMapperSheetSelector.Companion.ORIGINAL_ROW_ID_COLUMN
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class EtsyMapperSheetSelectorTest {
    @Test
    fun `headerRow should add the ORIGINAL_ROW_ID_COLUMN column to the header row`() {
        // Given a sample sheet with a header row
        val headerRow = UnvalidatedRow(
            rowNumber = 1,
            cells = listOf(
                UnvalidatedCell(
                    columnIndex = 0,
                    value = "TITLE",
                    type = CellType.String,
                ),
                UnvalidatedCell(
                    columnIndex = 1,
                    value = "DESCRIPTION",
                    type = CellType.String,
                ),
            ),
        )

        val dataRow = UnvalidatedRow(
            rowNumber = 2,
            cells = listOf(
                UnvalidatedCell(
                    columnIndex = 0,
                    value = "Sample Product",
                    type = CellType.String,
                ),
                UnvalidatedCell(
                    columnIndex = 1,
                    value = "Sample Description",
                    type = CellType.String,
                ),
            ),
        )

        val sheet = UnvalidatedSheet(
            name = "Sheet1",
            rows = listOf(headerRow, dataRow),
        )

        // When
        val selector = EtsyMapperSheetSelector()
        val enhancedHeaderRow = selector.headerRow(sheet)

        // Then
        assertThat(enhancedHeaderRow).isNotNull()
        assertThat(enhancedHeaderRow.cells).hasSize(3) // Original 2 columns + the new ORIGINAL_ROW_ID_COLUMN
        assertThat(enhancedHeaderRow.cells.last().value).isEqualTo(ORIGINAL_ROW_ID_COLUMN)
        assertThat(enhancedHeaderRow.cells.last().columnIndex).isEqualTo(2) // Index 2 after columns 0 and 1
    }

    @Test
    fun `headerRow should handle empty sheet`() {
        // Given an empty sheet
        val sheet = UnvalidatedSheet(
            name = "Sheet1",
            rows = listOf(),
        )

        // When
        val selector = EtsyMapperSheetSelector()
        val enhancedHeaderRow = selector.headerRow(sheet)

        // Then
        assertThat(enhancedHeaderRow.cells).hasSize(1) // Only the ORIGINAL_ROW_ID_COLUMN
        assertThat(enhancedHeaderRow.cells.last().value).isEqualTo(ORIGINAL_ROW_ID_COLUMN)
        assertThat(enhancedHeaderRow.cells.last().columnIndex).isEqualTo(1) // Single column at index 1 (1-indexed)
    }

    @Test
    fun `headerRow should not add ORIGINAL_ROW_ID_COLUMN if it already exists`() {
        // Given a sample sheet with a header row that already includes the ORIGINAL_ROW_ID_COLUMN
        val headerRow = UnvalidatedRow(
            rowNumber = 1,
            cells = listOf(
                UnvalidatedCell(
                    columnIndex = 0,
                    value = "TITLE",
                    type = CellType.String,
                ),
                UnvalidatedCell(
                    columnIndex = 1,
                    value = ORIGINAL_ROW_ID_COLUMN,
                    type = CellType.String,
                ),
            ),
        )

        val sheet = UnvalidatedSheet(
            name = "Sheet1",
            rows = listOf(headerRow),
        )

        // When
        val selector = EtsyMapperSheetSelector()
        val enhancedHeaderRow = selector.headerRow(sheet)

        // Then
        assertThat(enhancedHeaderRow).isNotNull()
        assertThat(enhancedHeaderRow.cells).hasSize(2) // Should not add duplicate column
        assertThat(enhancedHeaderRow.cells[1].value).isEqualTo(ORIGINAL_ROW_ID_COLUMN)
    }
}
