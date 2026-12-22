package com.faire.catalogs.bulk_products.images

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductOptionsTest {
    private val options = ProductOptions(
        listOf(
            PhotoSheetRow(3, "AB-1-RED", listOf(), optionValues = listOf("Dark Red", "S", "Natural")),
            PhotoSheetRow(4, "AB-1-RED", listOf(), optionValues = listOf("Dark Red", "M", null)),
            PhotoSheetRow(5, "AB-1-NAT", listOf(), optionValues = listOf("Natural", "10", "Gloss")),
        ),
    )

    @Test
    fun `rowsWithSku should give every row whose SKU folds to the text`() {
        assertThat(options.rowsWithSku("ab 1 red")).containsExactly(3, 4)
        assertThat(options.rowsWithSku("ab 1")).isEmpty()
    }

    @Test
    fun `rowsNamedBy should give the rows with a value found in one option dimension`() {
        assertThat(options.rowsNamedBy("dark red")).containsExactly(3, 4)
        assertThat(options.rowsNamedBy("gloss")).containsExactly(5)
    }

    @Test
    fun `rowsNamedBy should give no rows, but a match, for a value found in two option dimensions`() {
        assertThat(options.rowsNamedBy("natural")).isEmpty()
    }

    @Test
    fun `rowsNamedBy should give the row whose full option key in sheet order is the text`() {
        assertThat(options.rowsNamedBy("dark red m")).containsExactly(4)
        assertThat(options.rowsNamedBy("dark red s natural")).containsExactly(3)
        assertThat(options.rowsNamedBy("m dark red")).isNull()
    }

    @Test
    fun `rowsNamedBy should never read a digits-only or one-character value as an option value`() {
        assertThat(options.rowsNamedBy("10")).isNull()
        assertThat(options.rowsNamedBy("s")).isNull()
        assertThat(options.rowsNamedBy("blue")).isNull()
    }
}
