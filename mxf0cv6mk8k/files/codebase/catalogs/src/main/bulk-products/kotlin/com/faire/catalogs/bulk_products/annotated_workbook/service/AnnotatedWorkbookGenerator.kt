package com.faire.catalogs.bulk_products.annotated_workbook.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.service.ImportResultColumnIdentifier
import com.faire.catalogs.bulk_products.service.ImportResultColumnIdentifier.ISSUES
import com.faire.catalogs.bulk_products.service.ImportResultColumnIdentifier.ISSUE_CODES
import com.faire.catalogs.bulk_products.service.ImportResultColumnIdentifier.RESULT
import com.faire.common.mapToSet
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportIssue.Code.CODE_UNKNOWN
import org.apache.poi.ss.SpreadsheetVersion
import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.CellCopyPolicy
import org.apache.poi.ss.usermodel.CellStyle
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.Row
import org.apache.poi.ss.usermodel.Row.MissingCellPolicy.CREATE_NULL_AS_BLANK
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.ss.util.WorkbookUtil
import org.apache.poi.xssf.usermodel.XSSFRow
import org.apache.poi.xssf.usermodel.XSSFSheet
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.ByteArrayOutputStream
import java.io.InputStream

internal object AnnotatedWorkbookGenerator {
    private const val CHARACTER_WIDTH = 256
    private const val TRUNCATION_MARKER = "…"
    private const val FILE_ISSUE_COLUMN_WIDTH = 100
    private val MAX_CELL_TEXT_LENGTH = SpreadsheetVersion.EXCEL2007.maxTextLength
    private val MAX_COLUMN_COUNT = SpreadsheetVersion.EXCEL2007.maxColumns
    private val COLUMN_WIDTHS = mapOf(RESULT to 20, ISSUES to 60, ISSUE_CODES to 30)
    private val ROW_COPY_POLICY = CellCopyPolicy.Builder().copyHyperlink(false).mergedRegions(false).build()

    fun addImportResults(
        originalWorkbook: InputStream,
        content: AnnotatedWorkbookContent,
        labels: AnnotatedWorkbookLabels,
    ): ByteArray {
        return XSSFWorkbook(originalWorkbook).use { workbook ->
            val formatter = DataFormatter()
            val productSheet = workbook.getSheet(content.productSheetName)
            val identifierRow = productSheet?.firstOrNull { isIdentifierRow(it, formatter) }
            if (identifierRow != null) {
                val sheet = ProductSheet(productSheet, identifierRow, formatter)
                annotateProductSheet(sheet, content, labels)
                val rowSelection = content.rowSelection
                if (rowSelection != null) {
                    keepSelectedProducts(sheet, rowSelection)
                }
            }
            replaceImportIssuesSheet(workbook, productSheet, content.fileIssues, labels)
            val output = ByteArrayOutputStream()
            workbook.write(output)
            output.toByteArray()
        }
    }

    private fun annotateProductSheet(sheet: ProductSheet, content: AnnotatedWorkbookContent, labels: AnnotatedWorkbookLabels) {
        writeHeaders(sheet, labels)
        val dataRows = sheet.dataRows().associateBy { it.rowNum + 1 }
        for (row in dataRows.values) {
            sheet.reservedColumnIndices.mapNotNull { row.getCell(it) }.forEach { row.removeCell(it) }
        }

        val issuesStyle = sheet.sheet.workbook.createCellStyle().apply { wrapText = true }
        val tokenColumn = sheet.identifierColumns[PRODUCT_TOKEN.value]
        val firstDataRowNumber = sheet.identifierRow.rowNum + 2
        val rowNumbers = (dataRows.keys + content.rows.keys.filter { it >= firstDataRowNumber }).sorted()
        for (rowNumber in rowNumbers) {
            val existingRow = dataRows[rowNumber]
            val annotation = content.rows[rowNumber]
            if (annotation == null && (existingRow == null || sheet.isBlank(existingRow))) {
                continue
            }
            val row = existingRow ?: sheet.sheet.createRow(rowNumber - 1)
            val result = annotation?.result ?: content.resultForRowsWithoutOutcome
            val issues = annotation?.issues.orEmpty()
            if (result != null) {
                row.writeText(sheet.column(RESULT), labels.rowResults.getValue(result))
            }
            if (issues.isNotEmpty()) {
                row.writeText(sheet.column(ISSUES), issues.joinToString("\n") { it.message.orEmpty() }).cellStyle = issuesStyle
            }
            val codes = issues.toCodesText()
            if (codes != null) {
                row.writeText(sheet.column(ISSUE_CODES), codes)
            }
            val createdProductToken = annotation?.createdProductToken
            if (tokenColumn != null && createdProductToken != null && sheet.isBlank(row.getCell(tokenColumn))) {
                row.writeText(tokenColumn, createdProductToken)
            }
        }
    }

    private fun writeHeaders(sheet: ProductSheet, labels: AnnotatedWorkbookLabels) {
        val identifierRow = sheet.identifierRow
        val headerRow = if (identifierRow.rowNum > 0) sheet.sheet.getRow(0) ?: sheet.sheet.createRow(0) else null
        val headerStyle = boldStyle(sheet.sheet.workbook)
        for ((identifier, columnIndex) in sheet.reservedColumns) {
            identifierRow.writeText(columnIndex, identifier.value)
            headerRow?.writeText(columnIndex, labels.header(identifier))?.setCellStyle(headerStyle)
            sheet.sheet.setColumnWidth(columnIndex, COLUMN_WIDTHS.getValue(identifier) * CHARACTER_WIDTH)
        }
    }

    private fun keepSelectedProducts(sheet: ProductSheet, selection: AnnotatedRowSelection) {
        val dataRows = sheet.dataRows()
        val keptRowIndices = productGroups(sheet, dataRows.filterNot { sheet.isBlank(it) }, selection)
            .filter { group -> group.any { it.rowNum + 1 in selection.rowNumbers } }
            .flatten()
            .mapToSet { it.rowNum }
        val firstRemovedRowIndex = dataRows.firstOrNull { it.rowNum !in keptRowIndices }?.rowNum ?: return
        val rowsToMove = dataRows.filter { it.rowNum > firstRemovedRowIndex && it.rowNum in keptRowIndices }
        val newRowIndices = rowsToMove.withIndex().associate { (offset, row) -> row.rowNum to firstRemovedRowIndex + offset }
        val hyperlinks = sheet.sheet.hyperlinkList.filter { it.firstRow >= firstRemovedRowIndex }

        val parkingRowIndex = sheet.sheet.lastRowNum + 1
        for ((offset, row) in rowsToMove.withIndex()) {
            sheet.sheet.createRow(parkingRowIndex + offset).apply {
                copyRowFrom(row, ROW_COPY_POLICY)
                zeroHeight = row.zeroHeight
            }
        }
        dataRows.filter { it.rowNum >= firstRemovedRowIndex }.forEach { sheet.sheet.removeRow(it) }
        if (rowsToMove.isNotEmpty()) {
            sheet.sheet.shiftRows(parkingRowIndex, parkingRowIndex + rowsToMove.size - 1, firstRemovedRowIndex - parkingRowIndex)
        }

        hyperlinks.filter { it.firstRow !in newRowIndices }.forEach { sheet.sheet.removeHyperlink(it.firstRow, it.firstColumn) }
        for (hyperlink in hyperlinks) {
            val newRowIndex = newRowIndices[hyperlink.firstRow] ?: continue
            hyperlink.lastRow = newRowIndex + hyperlink.lastRow - hyperlink.firstRow
            hyperlink.firstRow = newRowIndex
        }
    }

    private fun productGroups(sheet: ProductSheet, rows: List<XSSFRow>, selection: AnnotatedRowSelection): List<List<XSSFRow>> {
        val tokenColumn = sheet.identifierColumns[PRODUCT_TOKEN.value]
        val nameColumn = sheet.identifierRow
            .firstOrNull { sheet.formatter.formatCellValue(it) in selection.productNameColumnIdentifiers }
            ?.columnIndex
        val groups = mutableListOf<MutableList<XSSFRow>>()
        var previousKey: String? = null
        for (row in rows) {
            val token = sheet.text(row, tokenColumn)
            val key = if (token.isNotEmpty()) "token:$token" else sheet.text(row, nameColumn).ifEmpty { null }?.let { "name:$it" }
            if (key != null && key == previousKey) {
                groups.last() += row
            } else {
                groups += mutableListOf(row)
            }
            previousKey = key
        }
        return groups
    }

    private fun replaceImportIssuesSheet(
        workbook: Workbook,
        productSheet: XSSFSheet?,
        fileIssues: List<BulkProductImportIssue>,
        labels: AnnotatedWorkbookLabels,
    ) {
        val sheetName = WorkbookUtil.createSafeSheetName(labels.importIssuesSheetName)
        val existingSheet = workbook.getSheet(sheetName)
        if (existingSheet != null && existingSheet != productSheet) {
            workbook.removeSheetAt(workbook.getSheetIndex(existingSheet))
        }
        if (fileIssues.isEmpty() || workbook.getSheet(sheetName) != null) return

        val sheet = workbook.createSheet(sheetName)
        val headerStyle = boldStyle(workbook)
        sheet.createRow(0).apply {
            createCell(0).apply {
                setCellValue(labels.issuesHeader)
                cellStyle = headerStyle
            }
            createCell(1).apply {
                setCellValue(labels.issueCodesHeader)
                cellStyle = headerStyle
            }
        }
        fileIssues.distinctBy { it.message }.forEachIndexed { index, issue ->
            sheet.createRow(index + 1).apply {
                createCell(0).setCellValue(issue.message.orEmpty().toCellText())
                val codes = listOf(issue).toCodesText()
                if (codes != null) {
                    createCell(1).setCellValue(codes)
                }
            }
        }
        sheet.setColumnWidth(0, FILE_ISSUE_COLUMN_WIDTH * CHARACTER_WIDTH)
        sheet.setColumnWidth(1, COLUMN_WIDTHS.getValue(ISSUE_CODES) * CHARACTER_WIDTH)
    }

    private fun isIdentifierRow(row: Row, formatter: DataFormatter): Boolean {
        val firstCell = row.firstOrNull() ?: return false
        return ProductColumnIdentifier.from(formatter.formatCellValue(firstCell)) != null
    }

    private fun boldStyle(workbook: Workbook): CellStyle {
        val font = workbook.createFont().apply { bold = true }
        return workbook.createCellStyle().apply { setFont(font) }
    }

    private fun AnnotatedWorkbookLabels.header(identifier: ImportResultColumnIdentifier): String {
        return when (identifier) {
            RESULT -> resultHeader
            ISSUES -> issuesHeader
            ISSUE_CODES -> issueCodesHeader
        }
    }

    private fun List<BulkProductImportIssue>.toCodesText(): String? {
        return mapNotNull { it.code }
            .filter { it != CODE_UNKNOWN }
            .distinct()
            .takeIf { it.isNotEmpty() }
            ?.joinToString(", ") { it.name }
            ?.toCellText()
    }

    private fun Row.writeText(columnIndex: Int, text: String): Cell {
        val cell = getCell(columnIndex, CREATE_NULL_AS_BLANK)
        cell.setBlank()
        cell.setCellValue(text.toCellText())
        return cell
    }

    private fun String.toCellText(): String {
        if (length <= MAX_CELL_TEXT_LENGTH) return this
        return take(MAX_CELL_TEXT_LENGTH - TRUNCATION_MARKER.length) + TRUNCATION_MARKER
    }

    private class ProductSheet(val sheet: XSSFSheet, val identifierRow: Row, val formatter: DataFormatter) {
        val identifierColumns = identifierRow.reversed().associate { formatter.formatCellValue(it) to it.columnIndex }
        val reservedColumns = resolveReservedColumns()
        val reservedColumnIndices = reservedColumns.values.toSet()

        fun column(identifier: ImportResultColumnIdentifier): Int = reservedColumns.getValue(identifier)

        fun dataRows(): List<XSSFRow> = sheet.filter { it.rowNum > identifierRow.rowNum }.map { it as XSSFRow }

        fun isBlank(row: Row): Boolean = row.all { it.columnIndex in reservedColumnIndices || isBlank(it) }

        fun isBlank(cell: Cell?): Boolean = cell == null || formatter.formatCellValue(cell).isBlank()

        fun text(row: Row, columnIndex: Int?): String {
            return columnIndex?.let { formatter.formatCellValue(row.getCell(it)).trim().lowercase() }.orEmpty()
        }

        private fun resolveReservedColumns(): Map<ImportResultColumnIdentifier, Int> {
            var nextFreeColumn = sheet.maxOf { it.lastCellNum.toInt() }.coerceAtLeast(0)
            val columns = ImportResultColumnIdentifier.entries.associateWith { identifier ->
                identifierColumns[identifier.value] ?: nextFreeColumn++
            }
            check(nextFreeColumn <= MAX_COLUMN_COUNT) { "No free columns left in sheet ${sheet.sheetName}" }
            return columns
        }
    }
}
