package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.products.search.indexer.service.SearchIndexSupplementalData
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class SearchIndexSupplementalDataTest {
    @Test
    fun `data classes preserve all fields`() {
        val optionTokenA = "po_option_a".toToken<PRODUCT_OPTION>()
        val optionTokenB = "po_option_b".toToken<PRODUCT_OPTION>()

        val data = SearchIndexSupplementalData(
            untranslatedProductName = "Test Product",
            optionData = mapOf(
                optionTokenA to SearchIndexSupplementalData.OptionData(
                    untranslatedName = "Small / Red",
                    onHandQuantity = Quantity.get(10),
                    availableQuantity = Quantity.get(8),
                ),
                optionTokenB to SearchIndexSupplementalData.OptionData(
                    untranslatedName = "Large / Blue",
                    onHandQuantity = InventoryQuantity.Untracked,
                    availableQuantity = InventoryQuantity.Untracked,
                ),
            ),
            isSearchable = false,
        )

        assertThat(data.untranslatedProductName).isEqualTo("Test Product")
        assertThat(data.isSearchable).isFalse()
        assertThat(data.optionData).hasSize(2)

        val dataA = data.optionData.getValue(optionTokenA)
        assertThat(dataA.untranslatedName).isEqualTo("Small / Red")
        assertThat(dataA.onHandQuantity).isEqualTo(Quantity.get(10))
        assertThat(dataA.availableQuantity).isEqualTo(Quantity.get(8))

        val dataB = data.optionData.getValue(optionTokenB)
        assertThat(dataB.untranslatedName).isEqualTo("Large / Blue")
        assertThat(dataB.onHandQuantity).isEqualTo(InventoryQuantity.Untracked)
        assertThat(dataB.availableQuantity).isEqualTo(InventoryQuantity.Untracked)
    }

    @Test
    fun `data classes support empty options`() {
        val data = SearchIndexSupplementalData(
            untranslatedProductName = "Empty Product",
            optionData = mapOf(),
            isSearchable = true,
        )

        assertThat(data.untranslatedProductName).isEqualTo("Empty Product")
        assertThat(data.optionData).isEmpty()
    }
}
