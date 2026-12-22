package com.faire.catalogs.bulk_products

import com.faire.localization.LocaleKey
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import com.ibm.icu.text.MessageFormat
import org.apache.poi.ss.usermodel.Row
import org.apache.poi.ss.usermodel.Workbook
import org.assertj.core.api.Assertions.assertThat
import java.util.ResourceBundle

private const val PRODUCTS_SHEET_INDEX = 1

object TemplateInstructionRowTestFixture {
    val locales: Set<LocaleKey> = LocaleKey.ALL_LOCALES + LocaleKey.ENGLISH_GB + LocaleKey.ENGLISH_AU

    fun assertRecognized(
        workbook: Workbook,
        instructionRowIndex: Int,
        identifierRowIndex: Int,
        displayNameRowIndex: Int,
        resolveReservedColumns: (UnvalidatedRow) -> Set<Int>,
        locale: LocaleKey,
        llmEnabled: Boolean,
    ) {
        val productsSheet = workbook.getSheetAt(PRODUCTS_SHEET_INDEX)
        val identifiers = productsSheet.getRow(identifierRowIndex).toUnvalidatedRow()
        val reservedColumns = resolveReservedColumns(identifiers)
        val instructions = productsSheet.getRow(instructionRowIndex).toUnvalidatedRow()
        val displayNames = productsSheet.getRow(displayNameRowIndex)
        val unrecognizedColumns = instructions.cells.asSequence()
            .filter { it.columnIndex !in reservedColumns && it.value.isNotBlank() }
            .filterNot { TemplateInstructionRowRecognizer.isInstructionText(it.value) }
            .map { displayNames.getCell(it.columnIndex).stringCellValue }
            .toList()

        assertThat(TemplateInstructionRowRecognizer.isInstructionRow(instructions, reservedColumns))
            .describedAs(
                "Instructions for %s (LLM enabled: %s); unrecognized columns: %s",
                locale,
                llmEnabled,
                unrecognizedColumns,
            )
            .isTrue()

        val imageColumn = identifiers.cells.single { it.value == ProductColumnIdentifier.PRODUCT_IMAGES.value }
        val imageColumnIndex = imageColumn.columnIndex
        val imageInstruction = instructions.cells.single { it.columnIndex == imageColumnIndex }.value
        assertThat(imageInstruction).isEqualTo(expectedImageInstruction(locale, llmEnabled))
    }

    private fun expectedImageInstruction(locale: LocaleKey, llmEnabled: Boolean): String {
        val expectedImageKey = if (llmEnabled) {
            "xlsx_bulk_uploader.product_images_recommended_one_row_subheader"
        } else {
            "xlsx_bulk_uploader.product_images_mandatory_one_row_subheader"
        }
        val javaLocale = locale.toJavaLocale()
        val bundle = ResourceBundle.getBundle(
            CatalogsBrandBulkProductsStringsBundleProvider().bundleResourcePath(),
            javaLocale,
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES),
        )
        return MessageFormat(bundle.getString(expectedImageKey), javaLocale).format(emptyArray<Any>())
    }
}

private fun Row.toUnvalidatedRow(): UnvalidatedRow {
    return UnvalidatedRow(
        rowNumber = rowNum + 1,
        cells = map { UnvalidatedCell(columnIndex = it.columnIndex, type = CellType.String, value = it.stringCellValue) },
    )
}
