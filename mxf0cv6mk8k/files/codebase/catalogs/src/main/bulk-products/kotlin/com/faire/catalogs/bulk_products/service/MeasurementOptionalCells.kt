package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WIDTH
import com.faire.catalogs.bulk_products.service.InvalidOptionalCell
import com.faire.common.mapToSet
import com.faire.localization.StringTranslator
import com.faire.xlsx.cells.ReadableCell
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier

internal object MeasurementOptionalCells {
    private val ITEM_WEIGHT_GROUP = setOf<ColumnIdentifier>(ITEM_WEIGHT, ITEM_WEIGHT_UNIT)
    private val ITEM_DIMENSIONS_GROUP = setOf<ColumnIdentifier>(
        ITEM_LENGTH,
        ITEM_WIDTH,
        ITEM_HEIGHT,
        ITEM_DIMENSIONS_UNIT,
    )
    private val CASE_WEIGHT_GROUP = setOf<ColumnIdentifier>(
        CASE_WEIGHT,
        CASE_WEIGHT_UNIT,
        CASE_PACKAGE_WEIGHT,
        CASE_PACKAGE_WEIGHT_UNIT,
        PACKAGED_WEIGHT,
        PACKAGED_WEIGHT_UNIT,
    )
    private val CASE_DIMENSIONS_GROUP = setOf<ColumnIdentifier>(
        CASE_LENGTH,
        CASE_WIDTH,
        CASE_HEIGHT,
        CASE_DIMENSIONS_UNIT,
        CASE_PACKAGE_LENGTH,
        CASE_PACKAGE_WIDTH,
        CASE_PACKAGE_HEIGHT,
        CASE_PACKAGE_DIMENSIONS_UNIT,
        PACKAGED_LENGTH,
        PACKAGED_WIDTH,
        PACKAGED_HEIGHT,
        PACKAGED_DIMENSIONS_UNIT,
    )
    private val GROUPS = listOf(
        ITEM_WEIGHT_GROUP,
        ITEM_DIMENSIONS_GROUP,
        CASE_WEIGHT_GROUP,
        CASE_DIMENSIONS_GROUP,
    )

    val DROPPABLE_COLUMNS: Set<ColumnIdentifier> = GROUPS.asSequence().flatten().toSet()

    fun isDroppable(identifier: ColumnIdentifier): Boolean = identifier in DROPPABLE_COLUMNS

    fun removePairedSuccessCells(
        parsedCells: MutableList<ReadableCell<ProductOrOptionData, out Any?>>,
        columnDefinitions: List<ColumnDefinition<ProductOrOptionData>>,
        droppedIdentifiers: Set<ColumnIdentifier>,
    ) {
        if (droppedIdentifiers.isEmpty()) return

        val suppressIndexes = columnDefinitions
            .asSequence()
            .filter { definition ->
                definition.identifier !in droppedIdentifiers &&
                    GROUPS.any { group ->
                        definition.identifier in group && droppedIdentifiers.any { it in group }
                    }
            }
            .mapToSet { it.columnIndex }
        if (suppressIndexes.isEmpty()) return

        parsedCells.removeAll { it.columnIndex in suppressIndexes }
    }

    fun dropIncompletePairs(
        productOrOptionData: ProductOrOptionData,
        stringTranslator: StringTranslator,
    ): List<InvalidOptionalCell> {
        val dropped = mutableListOf<InvalidOptionalCell>()
        if (productOrOptionData.hasItemWeightValue() && productOrOptionData.itemWeightUnit == null) {
            dropped.add(
                invalidCell(
                    ITEM_WEIGHT,
                    productOrOptionData.itemWeight,
                    stringTranslator,
                ),
            )
            productOrOptionData.revertItemWeightToExisting()
        }
        if (productOrOptionData.hasItemDimensionsValue() && productOrOptionData.itemDistanceUnit == null) {
            dropped.addAll(droppedItemDimensionCells(productOrOptionData, stringTranslator))
            productOrOptionData.revertItemDimensionsToExisting()
        }
        if (productOrOptionData.hasCaseWeightValue() && productOrOptionData.caseWeightUnit == null) {
            dropped.add(
                invalidCell(
                    productOrOptionData.caseWeightSourceColumn ?: CASE_WEIGHT,
                    productOrOptionData.caseWeight,
                    stringTranslator,
                ),
            )
            productOrOptionData.revertCaseWeightToExisting()
        }
        if (productOrOptionData.hasCaseDimensionsValue() && productOrOptionData.caseDistanceUnit == null) {
            dropped.addAll(droppedCaseDimensionCells(productOrOptionData, stringTranslator))
            productOrOptionData.revertCaseDimensionsToExisting()
        }
        return dropped
    }

    private fun droppedItemDimensionCells(
        productOrOptionData: ProductOrOptionData,
        stringTranslator: StringTranslator,
    ): List<InvalidOptionalCell> {
        return listOfNotNull(
            productOrOptionData.itemLength?.let { invalidCell(ITEM_LENGTH, it, stringTranslator) },
            productOrOptionData.itemWidth?.let { invalidCell(ITEM_WIDTH, it, stringTranslator) },
            productOrOptionData.itemHeight?.let { invalidCell(ITEM_HEIGHT, it, stringTranslator) },
        )
    }

    private fun droppedCaseDimensionCells(
        productOrOptionData: ProductOrOptionData,
        stringTranslator: StringTranslator,
    ): List<InvalidOptionalCell> {
        return listOfNotNull(
            productOrOptionData.caseLength?.let {
                invalidCell(productOrOptionData.caseLengthSourceColumn ?: CASE_LENGTH, it, stringTranslator)
            },
            productOrOptionData.caseWidth?.let {
                invalidCell(productOrOptionData.caseWidthSourceColumn ?: CASE_WIDTH, it, stringTranslator)
            },
            productOrOptionData.caseHeight?.let {
                invalidCell(productOrOptionData.caseHeightSourceColumn ?: CASE_HEIGHT, it, stringTranslator)
            },
        )
    }

    private fun invalidCell(
        identifier: ProductColumnIdentifier,
        value: Double?,
        stringTranslator: StringTranslator,
    ): InvalidOptionalCell {
        return InvalidOptionalCell(
            columnIdentifier = identifier,
            columnDisplayName = stringTranslator.get(headerKey(identifier)),
            value = value.toString(),
        )
    }

    private fun headerKey(identifier: ProductColumnIdentifier): String {
        return when (identifier) {
            ITEM_WEIGHT -> "xlsx_bulk_uploader.item_weight_header"
            ITEM_LENGTH -> "xlsx_bulk_uploader.item_length_header"
            ITEM_WIDTH -> "xlsx_bulk_uploader.item_width_header"
            ITEM_HEIGHT -> "xlsx_bulk_uploader.item_height_header"
            CASE_WEIGHT -> "xlsx_bulk_uploader.case_weight_header"
            CASE_LENGTH -> "xlsx_bulk_uploader.case_length_header"
            CASE_WIDTH -> "xlsx_bulk_uploader.case_width_header"
            CASE_HEIGHT -> "xlsx_bulk_uploader.case_height_header"
            CASE_PACKAGE_WEIGHT -> "xlsx_bulk_uploader.case_package_weight_header"
            CASE_PACKAGE_LENGTH -> "xlsx_bulk_uploader.case_package_length_header"
            CASE_PACKAGE_WIDTH -> "xlsx_bulk_uploader.case_package_width_header"
            CASE_PACKAGE_HEIGHT -> "xlsx_bulk_uploader.case_package_height_header"
            PACKAGED_WEIGHT -> "xlsx_bulk_uploader.packaged_weight_header"
            PACKAGED_LENGTH -> "xlsx_bulk_uploader.packaged_length_header"
            PACKAGED_WIDTH -> "xlsx_bulk_uploader.packaged_width_header"
            PACKAGED_HEIGHT -> "xlsx_bulk_uploader.packaged_height_header"
            else -> error("No header key for $identifier")
        }
    }
}
