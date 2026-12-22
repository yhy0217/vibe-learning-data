package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.BEST_SELLER
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FULFILLMENT_BARCODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GTIN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.REDUCED_TAX_RATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.RESTOCK_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.TARIFF_CODE
import com.faire.catalogs.bulk_products.service.DateOptionalCells
import com.faire.catalogs.bulk_products.service.FlagsOptionalCells
import com.faire.catalogs.bulk_products.service.InvalidOptionalCells
import com.faire.catalogs.bulk_products.service.InventoryOptionalCells
import com.faire.catalogs.bulk_products.service.MeasurementOptionalCells
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.SellingMethod
import com.faire.catalogs.bulk_products.service.TaxOptionalCells
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.ReadableCell
import com.faire.xlsx.columns.ColumnDefinition
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ITEM_HEIGHT_SAMPLE = 4.0

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class MeasurementOptionalCellsTest {
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)

    @Test
    fun `item and case measurement columns are droppable and sibling fields are not`() {
        assertThat(MeasurementOptionalCells.isDroppable(ITEM_WEIGHT)).isTrue()
        assertThat(MeasurementOptionalCells.isDroppable(ITEM_WEIGHT_UNIT)).isTrue()
        assertThat(MeasurementOptionalCells.isDroppable(ITEM_LENGTH)).isTrue()
        assertThat(MeasurementOptionalCells.isDroppable(ITEM_DIMENSIONS_UNIT)).isTrue()
        assertThat(MeasurementOptionalCells.isDroppable(PRODUCT_TYPE)).isFalse()
        assertThat(MeasurementOptionalCells.isDroppable(GTIN)).isFalse()
    }

    @Test
    fun `shared droppable set keeps identifier columns and drops dates through the date helper`() {
        assertThat(InvalidOptionalCells.shouldDropOptionalCell(column(0, SKU))).isTrue()
        assertThat(InvalidOptionalCells.shouldDropOptionalCell(column(1, GTIN))).isTrue()
        assertThat(InvalidOptionalCells.shouldDropOptionalCell(column(2, FULFILLMENT_BARCODE))).isTrue()
        assertThat(InvalidOptionalCells.shouldDropOptionalCell(column(3, TARIFF_CODE))).isTrue()
        assertThat(InvalidOptionalCells.shouldDropOptionalCell(column(4, ITEM_WEIGHT))).isTrue()
        assertThat(InvalidOptionalCells.shouldDropOptionalCell(column(6, PRODUCT_TYPE))).isTrue()
        assertThat(InvalidOptionalCells.shouldDropOptionalCell(column(7, STATUS_V2))).isTrue()
        assertThat(InvalidOptionalCells.shouldDropOptionalCell(column(5, RESTOCK_DATE))).isTrue()
        assertThat(InvalidOptionalCells.shouldDropOptionalCell(column(8, BEST_SELLER))).isTrue()
        assertThat(InvalidOptionalCells.shouldDropOptionalCell(column(9, ON_HAND_INVENTORY))).isTrue()
        assertThat(InvalidOptionalCells.shouldDropOptionalCell(column(10, REDUCED_TAX_RATE))).isTrue()
        assertThat(DateOptionalCells.isDroppable(RESTOCK_DATE)).isTrue()
        assertThat(FlagsOptionalCells.isDroppable(BEST_SELLER)).isTrue()
        assertThat(InventoryOptionalCells.isDroppable(ON_HAND_INVENTORY)).isTrue()
        assertThat(TaxOptionalCells.isDroppable(REDUCED_TAX_RATE)).isTrue()
        assertThat(MeasurementOptionalCells.isDroppable(SKU)).isFalse()
        assertThat(MeasurementOptionalCells.isDroppable(FULFILLMENT_BARCODE)).isFalse()
        assertThat(MeasurementOptionalCells.isDroppable(TARIFF_CODE)).isFalse()
        assertThat(MeasurementOptionalCells.isDroppable(RESTOCK_DATE)).isFalse()
        assertThat(MeasurementOptionalCells.isDroppable(BEST_SELLER)).isFalse()
        assertThat(MeasurementOptionalCells.isDroppable(ON_HAND_INVENTORY)).isFalse()
        assertThat(MeasurementOptionalCells.isDroppable(REDUCED_TAX_RATE)).isFalse()
    }

    @Test
    fun `omits the paired unit cell when the weight value was dropped`() {
        val parsedCells = mutableListOf<ReadableCell<ProductOrOptionData, out Any?>>(
            droppedCell(columnIndex = 0, value = "abc"),
            successCell(columnIndex = 1, value = "kg"),
        )

        MeasurementOptionalCells.removePairedSuccessCells(
            parsedCells = parsedCells,
            columnDefinitions = listOf(
                column(0, ITEM_WEIGHT),
                column(1, ITEM_WEIGHT_UNIT),
            ),
            droppedIdentifiers = setOf(ITEM_WEIGHT),
        )

        assertThat(parsedCells.map { it.columnIndex }).containsExactly(0)
    }

    @Test
    fun `omits sibling dimension values and the unit when one dimension was dropped`() {
        val parsedCells = mutableListOf<ReadableCell<ProductOrOptionData, out Any?>>(
            droppedCell(columnIndex = 0, value = "nope"),
            successCell(columnIndex = 1, value = 12.0),
            successCell(columnIndex = 2, value = "cm"),
        )

        MeasurementOptionalCells.removePairedSuccessCells(
            parsedCells = parsedCells,
            columnDefinitions = listOf(
                column(0, ITEM_LENGTH),
                column(1, ITEM_WIDTH),
                column(2, ITEM_DIMENSIONS_UNIT),
            ),
            droppedIdentifiers = setOf(ITEM_LENGTH),
        )

        assertThat(parsedCells.map { it.columnIndex }).containsExactly(0)
    }

    @Test
    fun `does not omit an unrelated measurement group`() {
        val parsedCells = mutableListOf<ReadableCell<ProductOrOptionData, out Any?>>(
            droppedCell(columnIndex = 0, value = "abc"),
            successCell(columnIndex = 1, value = 12.0),
            successCell(columnIndex = 2, value = "cm"),
        )

        MeasurementOptionalCells.removePairedSuccessCells(
            parsedCells = parsedCells,
            columnDefinitions = listOf(
                column(0, ITEM_WEIGHT),
                column(1, ITEM_LENGTH),
                column(2, ITEM_DIMENSIONS_UNIT),
            ),
            droppedIdentifiers = setOf(ITEM_WEIGHT),
        )

        assertThat(parsedCells.map { it.columnIndex }).containsExactly(0, 1, 2)
    }

    @Test
    fun `clears a new product weight that has no unit and records the original value`() {
        val data = ProductOrOptionData(itemWeight = 3.0).apply {
            setSellingMethod(SellingMethod.BY_THE_CASE)
        }

        val dropped = MeasurementOptionalCells.dropIncompletePairs(data, stringTranslator)

        assertThat(data.itemWeight).isNull()
        assertThat(data.itemWeightUnit).isNull()
        with(dropped.single()) {
            assertThat(columnIdentifier).isEqualTo(ITEM_WEIGHT)
            assertThat(value).isEqualTo("3.0")
        }
    }

    @Test
    fun `clears every populated dimension when the unit is missing`() {
        val data = ProductOrOptionData(itemLength = 12.0, itemWidth = 8.0, itemHeight = ITEM_HEIGHT_SAMPLE).apply {
            setSellingMethod(SellingMethod.BY_THE_CASE)
        }

        val dropped = MeasurementOptionalCells.dropIncompletePairs(data, stringTranslator)

        assertThat(data.itemLength).isNull()
        assertThat(data.itemWidth).isNull()
        assertThat(data.itemHeight).isNull()
        assertThat(dropped.map { it.columnIdentifier }).containsExactly(ITEM_LENGTH, ITEM_WIDTH, ITEM_HEIGHT)
    }

    @Test
    fun `restores existing measurements on an edit instead of clearing them`() {
        val existing = ProductOption(
            lifecycleState = PUBLISHED,
            measurements = Measurements(weight = 2.0, massUnit = MassUnit.KILOGRAMS),
        )
        val data = ProductOrOptionData().fillOptionLevelData(existing, brandManagedOnHandQuantity = null).apply {
            setSellingMethod(SellingMethod.BY_THE_CASE)
            itemWeight = 9.0
            itemWeightUnit = null
        }

        val dropped = MeasurementOptionalCells.dropIncompletePairs(data, stringTranslator)

        assertThat(data.itemWeight).isEqualTo(2.0)
        assertThat(data.itemWeightUnit).isEqualTo(MassUnit.KILOGRAMS)
        assertThat(dropped.single().columnIdentifier).isEqualTo(ITEM_WEIGHT)
        assertThat(dropped.single().value).isEqualTo("9.0")
    }

    @Test
    fun `records the alias column that wrote case weight when the unit is missing`() {
        val data = ProductOrOptionData().apply {
            setSellingMethod(SellingMethod.BY_THE_CASE)
            applyCaseWeight(4.0, PACKAGED_WEIGHT)
        }

        val dropped = MeasurementOptionalCells.dropIncompletePairs(data, stringTranslator)

        assertThat(dropped.single().columnIdentifier).isEqualTo(PACKAGED_WEIGHT)
        assertThat(dropped.single().value).isEqualTo("4.0")
    }

    @Test
    fun `records the alias column that wrote case dimensions when the unit is missing`() {
        val data = ProductOrOptionData().apply {
            setSellingMethod(SellingMethod.BY_THE_CASE)
            applyCaseLength(12.0, CASE_PACKAGE_LENGTH)
        }

        val dropped = MeasurementOptionalCells.dropIncompletePairs(data, stringTranslator)

        assertThat(dropped.single().columnIdentifier).isEqualTo(CASE_PACKAGE_LENGTH)
        assertThat(dropped.single().value).isEqualTo("12.0")
    }

    @Test
    fun `records canonical case weight when no source column was tracked`() {
        val data = ProductOrOptionData(caseWeight = 5.0).apply {
            setSellingMethod(SellingMethod.BY_THE_CASE)
        }

        val dropped = MeasurementOptionalCells.dropIncompletePairs(data, stringTranslator)

        assertThat(dropped.single().columnIdentifier).isEqualTo(CASE_WEIGHT)
        assertThat(dropped.single().value).isEqualTo("5.0")
    }

    private fun column(index: Int, identifier: ProductColumnIdentifier): ColumnDefinition<ProductOrOptionData> {
        val definition = mockk<ColumnDefinition<ProductOrOptionData>>()
        every { definition.columnIndex } returns index
        every { definition.identifier } returns identifier
        return definition
    }

    private fun droppedCell(columnIndex: Int, value: String): ReadableCell<ProductOrOptionData, String> {
        return ReadableCell(columnIndex, CellType.String, value) { entity, _ -> entity }
    }

    private fun successCell(columnIndex: Int, value: Any): ReadableCell<ProductOrOptionData, Any> {
        return ReadableCell(columnIndex, CellType.String, value) { entity, _ -> entity }
    }
}
