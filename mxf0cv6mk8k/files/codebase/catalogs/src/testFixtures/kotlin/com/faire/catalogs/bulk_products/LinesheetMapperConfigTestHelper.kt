package com.faire.catalogs.bulk_products

import com.faire.xlsx.sheets.WritableSheet
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat

/**
 * Helper class to test linesheet mapper configs
 */
class LinesheetMapperConfigTestHelper @Inject internal constructor() {
    fun assertSheet(
        sheet: WritableSheet,
        expectedNumRows: Int,
        expectedNumColumns: Int,
        expectedSheetName: String = "Products",
    ) {
        with(sheet) {
            assertThat(name).isEqualTo(expectedSheetName)
            assertThat(rows).hasSize(expectedNumRows)
            assertThat(rows[0].cells).hasSize(expectedNumColumns)
        }
    }

    fun assertColumn(
        sheet: WritableSheet,
        expectedColumnName: String,
        columnIndex: Int,
        headerOnly: Boolean = false,
        expectedColumnValue: String? = null,
    ) {
        with(sheet) {
            assertThat(rows[0].cells.firstOrNull { it.columnIndex == columnIndex }?.value).isEqualTo(expectedColumnName)

            if (headerOnly) {
                return
            }

            for (rowIndex in 1 until rows.size) {
                val columnCell = rows[rowIndex].cells.firstOrNull { it.columnIndex == columnIndex }

                // checks the column exists in the row
                assertThat(columnCell).isNotNull()

                // checks specific cell value or not empty
                if (expectedColumnValue == null) {
                    assertThat(columnCell?.value).isNotEqualTo("")
                } else {
                    assertThat(columnCell?.value).isEqualTo(expectedColumnValue)
                }
            }
        }
    }

    fun assertRow(
        sheet: WritableSheet,
        rowIndex: Int,
        expectedValues: List<String>,
    ) {
        with(sheet.rows[rowIndex]) {
            assertThat(cells).hasSize(expectedValues.size)
            for (index in cells.indices) {
                assertThat(cells[index].value).isEqualTo(expectedValues[index])
            }
        }
    }
}
