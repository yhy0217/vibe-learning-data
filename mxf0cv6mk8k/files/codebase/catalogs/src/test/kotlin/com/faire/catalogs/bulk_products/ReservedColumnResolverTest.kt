package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.ImportResultColumnIdentifier
import com.faire.catalogs.bulk_products.service.ReservedColumnResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val UNKNOWN_IDENTIFIER = "foo"
private const val UNSHIPPED_RESERVED_LOOKALIKE = "faire_import_future_column"
private const val ROW_NUMBER = 4

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ReservedColumnResolverTest {
    private val knownIdentifiers = listOf(
        ProductColumnIdentifier.PRODUCT_NAME.value,
        ProductColumnIdentifier.PRODUCT_TYPE.value,
    )

    @Test
    fun `reserved identifiers after the product columns are not unidentified`() {
        val identifiers = knownIdentifiers + ImportResultColumnIdentifier.entries.map { it.value }

        assertThat(ReservedColumnResolver.unidentifiedColumnPositions(identifiers, knownIdentifiers.toSet())).isEmpty()
    }

    @Test
    fun `any subset of reserved identifiers is accepted`() {
        val identifiers = knownIdentifiers + ImportResultColumnIdentifier.ISSUES.value

        assertThat(ReservedColumnResolver.unidentifiedColumnPositions(identifiers, knownIdentifiers.toSet())).isEmpty()
    }

    @Test
    fun `an unshipped identifier with the reserved naming is unidentified`() {
        val identifiers = knownIdentifiers + ImportResultColumnIdentifier.RESULT.value + UNSHIPPED_RESERVED_LOOKALIKE

        assertThat(ReservedColumnResolver.unidentifiedColumnPositions(identifiers, knownIdentifiers.toSet())).containsExactly(3)
    }

    @Test
    fun `a reserved identifier before a product column is unidentified`() {
        val identifiers = listOf(
            ProductColumnIdentifier.PRODUCT_NAME.value,
            ImportResultColumnIdentifier.RESULT.value,
            ProductColumnIdentifier.PRODUCT_TYPE.value,
        )

        assertThat(ReservedColumnResolver.unidentifiedColumnPositions(identifiers, knownIdentifiers.toSet())).containsExactly(1)
    }

    @Test
    fun `a repeated reserved identifier is unidentified`() {
        val identifiers = knownIdentifiers +
            ImportResultColumnIdentifier.ISSUES.value +
            ImportResultColumnIdentifier.ISSUES.value

        assertThat(ReservedColumnResolver.unidentifiedColumnPositions(identifiers, knownIdentifiers.toSet())).containsExactly(3)
    }

    @Test
    fun `unknown identifiers are still unidentified next to reserved ones`() {
        val identifiers = knownIdentifiers +
            UNKNOWN_IDENTIFIER +
            ImportResultColumnIdentifier.ISSUES.value +
            ""

        assertThat(ReservedColumnResolver.unidentifiedColumnPositions(identifiers, knownIdentifiers.toSet())).containsExactly(2, 4)
    }

    @Test
    fun `reserved column indices come from the identifier cells physical columns`() {
        val identifierRow = row(
            0 to ProductColumnIdentifier.PRODUCT_NAME.value,
            1 to ProductColumnIdentifier.PRODUCT_TYPE.value,
            5 to ImportResultColumnIdentifier.RESULT.value,
            6 to ImportResultColumnIdentifier.ISSUES.value,
            7 to UNSHIPPED_RESERVED_LOOKALIKE,
        )

        assertThat(ReservedColumnResolver.reservedColumnIndices(identifierRow)).containsExactlyInAnyOrder(5, 6)
    }

    @Test
    fun `row with text only in reserved columns is blank`() {
        val dataRow = row(0 to " ", 5 to "Product type is invalid")

        assertThat(ReservedColumnResolver.isBlankOutsideReservedColumns(dataRow, setOf(5))).isTrue()
    }

    @Test
    fun `row with text outside reserved columns is not blank`() {
        val dataRow = row(1 to "Blanket", 5 to "Product type is invalid")

        assertThat(ReservedColumnResolver.isBlankOutsideReservedColumns(dataRow, setOf(5))).isFalse()
    }

    @Test
    fun `row with text in an unidentified column is not blank`() {
        val dataRow = row(7 to "Brand note")

        assertThat(ReservedColumnResolver.isBlankOutsideReservedColumns(dataRow, setOf(5))).isFalse()
    }

    private fun row(vararg cells: Pair<Int, String>): UnvalidatedRow {
        return UnvalidatedRow(
            rowNumber = ROW_NUMBER,
            cells = cells.map { (columnIndex, value) -> UnvalidatedCell(columnIndex, CellType.String, value) },
        )
    }
}
