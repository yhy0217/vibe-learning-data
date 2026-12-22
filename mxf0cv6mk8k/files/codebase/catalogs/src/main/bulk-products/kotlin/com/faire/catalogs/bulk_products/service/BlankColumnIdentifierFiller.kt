package com.faire.catalogs.bulk_products.service

import com.faire.api.NotFoundException
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CONTINUE_SELLING_OUT_OF_STOCK
import com.faire.catalogs.bulk_products.attributes.service.AttributeColumnIdentifierToAttributeTokenLookupProvider
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val CONTINUE_SELLING_HEADER_KEYS = listOf(
    "xlsx_bulk_uploader.continue_selling_header",
    "xlsx_bulk_uploader.continue_selling_header_fulfilled_by_faire",
)

@Singleton
internal class BlankColumnIdentifierFiller @Inject constructor(
    private val columnSetGeneratorProvider: ColumnSetGeneratorProvider,
    private val attributeTokenLookupProvider: AttributeColumnIdentifierToAttributeTokenLookupProvider,
    private val stringTranslator: StringTranslator,
) {
    fun fillFromHeaders(
        importType: ImportType,
        rowsAboveIdentifierRow: List<UnvalidatedRow>,
        identifierRow: UnvalidatedRow,
    ): UnvalidatedRow {
        if (identifierRow.cells.none { it.value.isBlank() }) return identifierRow

        val identifierByUniqueHeaderText = identifierByUniqueHeaderText(importType)
        val headerRow = rowsAboveIdentifierRow.maxByOrNull { row ->
            row.cells.count { it.value.trim() in identifierByUniqueHeaderText }
        } ?: return identifierRow
        val headerTextByColumnIndex = headerRow.cells.associate { it.columnIndex to it.value.trim() }

        val filledCells = identifierRow.cells.map { cell ->
            val identifierFromHeader = if (cell.value.isBlank()) {
                headerTextByColumnIndex[cell.columnIndex]?.let { identifierByUniqueHeaderText[it] }
            } else {
                null
            }
            if (identifierFromHeader == null) {
                cell
            } else {
                UnvalidatedCell(
                    columnIndex = cell.columnIndex,
                    type = cell.type,
                    value = identifierFromHeader,
                    hyperlink = cell.hyperlink,
                )
            }
        }

        return UnvalidatedRow(rowNumber = identifierRow.rowNumber, cells = filledCells, key = identifierRow.key)
    }

    private fun identifierByUniqueHeaderText(importType: ImportType): Map<String, String> {
        val columnSetGenerator = columnSetGeneratorProvider.get(importType)
        val unmappedTaxonomyAttributeColumns = TaxonomyAttributeColumns.IDENTIFIERS_BUILT_FROM_TAXONOMY_MAPPING -
            attributeTokenLookupProvider.getMapping().keys
        val identifiersByHeader = ProductColumnIdentifier.entries
            .filterNot { it in unmappedTaxonomyAttributeColumns }
            .flatMap { identifier ->
                try {
                    columnSetGenerator.generateForImporting(listOf(identifier.value))
                } catch (_: DeprecatedColumnException) {
                    listOf()
                } catch (_: IllegalStateException) {
                    listOf()
                } catch (_: NotFoundException) {
                    listOf()
                }
            }
            .groupBy(keySelector = { it.displayName.trim() }, valueTransform = { it.identifier.value })

        // A template downloaded before the brand's FBF status changed still carries the other header.
        val continueSellingHeaders = CONTINUE_SELLING_HEADER_KEYS
            .map { stringTranslator.get(it).trim() }
            .filterNot { it in identifiersByHeader }
            .associateWith { listOf(CONTINUE_SELLING_OUT_OF_STOCK.value) }

        return (identifiersByHeader + continueSellingHeaders)
            .filterValues { it.size == 1 }
            .mapValues { (_, identifiers) -> identifiers.single() }
    }
}
