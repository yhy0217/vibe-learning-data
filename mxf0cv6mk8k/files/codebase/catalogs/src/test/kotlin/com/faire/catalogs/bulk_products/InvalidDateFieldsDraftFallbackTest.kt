package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.RESTOCK_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_END_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_START_DATE
import com.faire.catalogs.bulk_products.service.InvalidDateFieldsDraftFallback
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone.UTC
import org.junit.jupiter.api.Test

private const val SHIP_BY_END_HEADER = "Ship By End Date"
private const val ORDER_BY_HEADER = "Deadline To Order"
private const val RESTOCK_HEADER = "Restock Date"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class InvalidDateFieldsDraftFallbackTest {
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)

    init {
        every { stringTranslator.get("xlsx_bulk_uploader.ship_by_end_header") } returns SHIP_BY_END_HEADER
        every { stringTranslator.get("xlsx_bulk_uploader.order_by_header") } returns ORDER_BY_HEADER
        every { stringTranslator.get("xlsx_bulk_uploader.restock_date_header") } returns RESTOCK_HEADER
    }

    @Test
    fun `clears a ship-by end date that has no start date on a new product`() {
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            shipByEndDate = DateTime(2016, 2, 10, 0, 0, UTC),
        )

        InvalidDateFieldsDraftFallback.apply(listOf(row(data)), stringTranslator)

        assertThat(data.shipByEndDate).isNull()
        with(data.invalidOptionalCells.single()) {
            assertThat(columnIdentifier).isEqualTo(SHIP_BY_END_DATE)
            assertThat(columnDisplayName).isEqualTo(SHIP_BY_END_HEADER)
            assertThat(value).isEqualTo("2016-02-10")
        }
    }

    @Test
    fun `clears a ship-by end date that is before the start date`() {
        val start = DateTime(2016, 1, 10, 0, 0, UTC)
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            shipByStartDate = start,
            shipByEndDate = start.minusDays(1),
        )

        InvalidDateFieldsDraftFallback.apply(listOf(row(data)), stringTranslator)

        assertThat(data.shipByEndDate).isNull()
        assertThat(data.shipByStartDate).isEqualTo(start)
        assertThat(data.invalidOptionalCells.single().columnIdentifier).isEqualTo(SHIP_BY_END_DATE)
    }

    @Test
    fun `clears an order-by date that is after the ship-by start date`() {
        val start = DateTime(2016, 1, 10, 0, 0, UTC)
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            shipByStartDate = start,
            orderByDate = start.plusDays(1),
        )

        InvalidDateFieldsDraftFallback.apply(listOf(row(data)), stringTranslator)

        assertThat(data.orderByDate).isNull()
        assertThat(data.shipByStartDate).isEqualTo(start)
        assertThat(data.invalidOptionalCells.single().columnIdentifier).isEqualTo(ORDER_BY_DATE)
    }

    @Test
    fun `clears out-of-range restock order-by and ship-by end dates and leaves ship-by start`() {
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            shipByStartDate = DateTime(1900, 1, 1, 0, 0, UTC),
            shipByEndDate = DateTime(1900, 1, 2, 0, 0, UTC),
            orderByDate = DateTime(1900, 1, 1, 0, 0, UTC),
            restockDate = DateTime(3625, 1, 1, 0, 0, UTC),
        )

        InvalidDateFieldsDraftFallback.apply(listOf(row(data)), stringTranslator)

        assertThat(data.shipByStartDate).isEqualTo(DateTime(1900, 1, 1, 0, 0, UTC))
        assertThat(data.shipByEndDate).isNull()
        assertThat(data.orderByDate).isNull()
        assertThat(data.restockDate).isNull()
        assertThat(data.invalidOptionalCells.map { it.columnIdentifier }).containsExactly(
            SHIP_BY_END_DATE,
            ORDER_BY_DATE,
            RESTOCK_DATE,
        )
        assertThat(data.invalidOptionalCells.map { it.columnIdentifier }).doesNotContain(SHIP_BY_START_DATE)
    }

    @Test
    fun `clears restock date on an unpublished row`() {
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.UNPUBLISHED,
            restockDate = DateTime(2016, 6, 1, 0, 0, UTC),
        )

        InvalidDateFieldsDraftFallback.apply(listOf(row(data)), stringTranslator)

        assertThat(data.restockDate).isNull()
        assertThat(data.status).isEqualTo(ProductOrOptionStatus.UNPUBLISHED)
        assertThat(data.invalidOptionalCells.single().columnIdentifier).isEqualTo(RESTOCK_DATE)
    }

    @Test
    fun `restores existing dates on an edit instead of clearing them`() {
        val existingStart = DateTime(2016, 1, 5, 0, 0, UTC)
        val existingEnd = existingStart.plusDays(5)
        val existingOrderBy = existingStart.minusDays(1)
        val existingRestock = DateTime(2016, 3, 1, 0, 0, UTC)
        val data = ProductOrOptionData(
            existingProduct = Product(token = "p_existing"),
            existingProductOption = ProductOption(
                expectedShipDate = existingStart.millis,
                expectedShipWindowDays = 5,
                stopSellingAt = existingOrderBy.millis,
                backorderedUntilDate = existingRestock.millis,
            ),
            status = ProductOrOptionStatus.PUBLISHED,
            shipByStartDate = DateTime(2016, 1, 10, 0, 0, UTC),
            shipByEndDate = DateTime(2016, 1, 9, 0, 0, UTC),
            orderByDate = DateTime(2016, 1, 20, 0, 0, UTC),
            restockDate = DateTime(3625, 1, 1, 0, 0, UTC),
        )

        InvalidDateFieldsDraftFallback.apply(listOf(row(data)), stringTranslator)

        assertThat(data.shipByEndDate).isEqualTo(existingEnd)
        assertThat(data.orderByDate).isEqualTo(existingOrderBy)
        assertThat(data.restockDate).isEqualTo(existingRestock)
        assertThat(data.invalidOptionalCells.map { it.columnIdentifier }).containsExactly(
            SHIP_BY_END_DATE,
            ORDER_BY_DATE,
            RESTOCK_DATE,
        )
    }

    @Test
    fun `clears restored restock on an unpublished edit`() {
        val data = ProductOrOptionData(
            existingProduct = Product(token = "p_existing"),
            existingProductOption = ProductOption(
                backorderedUntilDate = DateTime(2016, 3, 1, 0, 0, UTC).millis,
            ),
            status = ProductOrOptionStatus.UNPUBLISHED,
            restockDate = DateTime(2016, 6, 1, 0, 0, UTC),
        )

        InvalidDateFieldsDraftFallback.apply(listOf(row(data)), stringTranslator)

        assertThat(data.restockDate).isNull()
        assertThat(data.invalidOptionalCells.single().columnIdentifier).isEqualTo(RESTOCK_DATE)
    }

    @Test
    fun `clears restored ship-by end when it is still before the new start`() {
        val existingStart = DateTime(2016, 1, 5, 0, 0, UTC)
        val newStart = DateTime(2016, 2, 1, 0, 0, UTC)
        val data = ProductOrOptionData(
            existingProduct = Product(token = "p_existing"),
            existingProductOption = ProductOption(
                expectedShipDate = existingStart.millis,
                expectedShipWindowDays = 5,
            ),
            status = ProductOrOptionStatus.PUBLISHED,
            shipByStartDate = newStart,
            shipByEndDate = newStart.minusDays(1),
        )

        InvalidDateFieldsDraftFallback.apply(listOf(row(data)), stringTranslator)

        assertThat(data.shipByEndDate).isNull()
        assertThat(data.shipByStartDate).isEqualTo(newStart)
        assertThat(data.invalidOptionalCells.single().columnIdentifier).isEqualTo(SHIP_BY_END_DATE)
    }

    @Test
    fun `clears restored ship-by end when the sheet has no start date`() {
        val existingStart = DateTime(2016, 1, 5, 0, 0, UTC)
        val data = ProductOrOptionData(
            existingProduct = Product(token = "p_existing"),
            existingProductOption = ProductOption(
                expectedShipDate = existingStart.millis,
                expectedShipWindowDays = 5,
            ),
            status = ProductOrOptionStatus.PUBLISHED,
            shipByEndDate = DateTime(2016, 2, 10, 0, 0, UTC),
        )

        InvalidDateFieldsDraftFallback.apply(listOf(row(data)), stringTranslator)

        assertThat(data.shipByEndDate).isNull()
        assertThat(data.invalidOptionalCells.single().columnIdentifier).isEqualTo(SHIP_BY_END_DATE)
    }

    @Test
    fun `clears restored order-by when it is still after the new start`() {
        val newStart = DateTime(2016, 1, 10, 0, 0, UTC)
        val existingOrderBy = DateTime(2016, 1, 20, 0, 0, UTC)
        val data = ProductOrOptionData(
            existingProduct = Product(token = "p_existing"),
            existingProductOption = ProductOption(
                stopSellingAt = existingOrderBy.millis,
            ),
            status = ProductOrOptionStatus.PUBLISHED,
            shipByStartDate = newStart,
            orderByDate = newStart.plusDays(5),
        )

        InvalidDateFieldsDraftFallback.apply(listOf(row(data)), stringTranslator)

        assertThat(data.orderByDate).isNull()
        assertThat(data.shipByStartDate).isEqualTo(newStart)
        assertThat(data.invalidOptionalCells.single().columnIdentifier).isEqualTo(ORDER_BY_DATE)
    }

    @Test
    fun `leaves valid date relationships untouched`() {
        val start = DateTime(2016, 1, 10, 0, 0, UTC)
        val data = ProductOrOptionData(
            status = ProductOrOptionStatus.PUBLISHED,
            shipByStartDate = start,
            shipByEndDate = start.plusDays(5),
            orderByDate = start.minusDays(1),
            restockDate = DateTime(2016, 6, 1, 0, 0, UTC),
        )

        InvalidDateFieldsDraftFallback.apply(listOf(row(data)), stringTranslator)

        assertThat(data.shipByEndDate).isEqualTo(start.plusDays(5))
        assertThat(data.orderByDate).isEqualTo(start.minusDays(1))
        assertThat(data.restockDate).isEqualTo(DateTime(2016, 6, 1, 0, 0, UTC))
        assertThat(data.invalidOptionalCells).isEmpty()
    }

    private fun row(data: ProductOrOptionData): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(rowNumber = 0, productOrOptionData = data, rowGroupHasErrors = false)
    }
}
