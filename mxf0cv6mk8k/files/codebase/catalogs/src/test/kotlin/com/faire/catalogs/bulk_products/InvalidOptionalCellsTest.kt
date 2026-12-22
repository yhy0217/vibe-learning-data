package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FULFILLMENT_BARCODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GTIN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.TARIFF_CODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_TESTER_PRICE
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.CONVERSION_INVALID_VALUE
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.CONVERSION_VALUE_TOO_LONG
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.EDIT_INVALID_VALUE
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.EDIT_VALUE_TOO_LONG
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.REQUESTED_INVALID_VALUE
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.REQUESTED_VALUE_TOO_LONG
import com.faire.catalogs.bulk_products.service.InvalidOptionalCell
import com.faire.catalogs.bulk_products.service.InvalidOptionalCells
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_INVALID_VALUE
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_VALUE_TOO_LONG
import com.faire.proto.data.FaireMoney
import com.faire.xlsx.columns.ColumnDefinition
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class InvalidOptionalCellsTest {
    private val droppedTesterPrice = InvalidOptionalCell(
        columnIdentifier = USD_TESTER_PRICE,
        columnDisplayName = "Tester Price (USD)",
        value = "abc",
    )

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.MATCH_ALL, names = [".*_TESTER_PRICE"])
    fun `tester price is droppable`(testerPriceColumn: ProductColumnIdentifier) {
        val column = mockk<ColumnDefinition<ProductOrOptionData>> {
            every { identifier } returns testerPriceColumn
        }

        assertThat(InvalidOptionalCells.shouldDropOptionalCell(column)).isTrue()
    }

    @Test
    fun `uses a valid sibling price for only the dropped tester price currency`() {
        val invalidRow = ProductOrOptionData(invalidOptionalCells = listOf(droppedTesterPrice))
        val price = FaireMoney(amountCents = 500L, currency = "USD")
        val canadianPrice = FaireMoney(amountCents = 700L, currency = "CAD")
        val sibling = ProductOrOptionData(testerPrice = price, canadianTesterPrice = canadianPrice)

        InvalidOptionalCells.reconcileNewProductTesterPrices(listOf(invalidRow, sibling))

        with(invalidRow) {
            assertThat(testerPrice).isEqualTo(price)
            assertThat(canadianTesterPrice).isNull()
            assertThat(invalidOptionalCells).containsExactly(droppedTesterPrice)
        }
    }

    @Test
    fun `leaves dropped and valid tester prices unchanged when siblings disagree`() {
        val droppedRow = ProductOrOptionData(invalidOptionalCells = listOf(droppedTesterPrice))
        val firstPrice = FaireMoney(amountCents = 500L, currency = "USD")
        val secondPrice = FaireMoney(amountCents = 600L, currency = "USD")
        val rows = listOf(
            ProductOrOptionData(testerPrice = firstPrice),
            droppedRow,
            ProductOrOptionData(testerPrice = secondPrice),
        )

        InvalidOptionalCells.reconcileNewProductTesterPrices(rows)

        assertThat(rows.map { it.testerPrice }).containsExactly(firstPrice, null, secondPrice)
    }

    @Test
    fun `sku and fulfillment barcode use the too-long issue code and note keys`() {
        for (column in listOf(SKU, FULFILLMENT_BARCODE)) {
            assertThat(InvalidOptionalCells.issueCode(column)).isEqualTo(DRAFT_VALUE_TOO_LONG)
            assertThat(InvalidOptionalCells.conversionNoteKey(column)).isEqualTo(CONVERSION_VALUE_TOO_LONG)
            assertThat(InvalidOptionalCells.requestedNoteKey(column)).isEqualTo(REQUESTED_VALUE_TOO_LONG)
            assertThat(InvalidOptionalCells.editNoteKey(column)).isEqualTo(EDIT_VALUE_TOO_LONG)
        }
    }

    @Test
    fun `gtin tariff and other droppable columns use the invalid-value issue code and note keys`() {
        for (column in listOf(GTIN, TARIFF_CODE, PRODUCT_TYPE)) {
            assertThat(InvalidOptionalCells.issueCode(column)).isEqualTo(DRAFT_INVALID_VALUE)
            assertThat(InvalidOptionalCells.conversionNoteKey(column)).isEqualTo(CONVERSION_INVALID_VALUE)
            assertThat(InvalidOptionalCells.requestedNoteKey(column)).isEqualTo(REQUESTED_INVALID_VALUE)
            assertThat(InvalidOptionalCells.editNoteKey(column)).isEqualTo(EDIT_INVALID_VALUE)
        }
    }
}
