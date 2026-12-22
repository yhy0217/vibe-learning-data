package com.faire.layout.retailer_assistant

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantOrderMinimumsTest {
    @Test
    fun `a pre-pack needs its own minimum order quantity or one cart item`() {
        val prePack = ProductOption(type = ProductOption.Type.PRE_PACK, minOrderQuantity = 3)
        val barePrePack = ProductOption(type = ProductOption.Type.PRE_PACK)
        val product = LayoutProduct(minOrderQuantity = 5)

        assertThat(minCartItems(prePack, product, requiredCustomizationMinOrderQuantity = 20)).isEqualTo(3)
        assertThat(minCartItems(barePrePack, product.copy(minOrderQuantity = null))).isEqualTo(1)
    }

    @Test
    fun `pre-packs keep the per-style minimum for loose sizes and need one pack themselves`() {
        val looseSize = ProductOption(minOrderQuantity = 2)
        val prePack = ProductOption(type = ProductOption.Type.PRE_PACK, minOrderQuantity = 1)
        val product = LayoutProduct(minOrderQuantity = 2, perStyleMinOrderQuantity = 12)

        with(RetailerAssistantOrderMinimums) {
            assertThat(hasPrePacks(listOf(looseSize, prePack))).isTrue()
            assertThat(perStyleMinOrderQuantity(product)).isEqualTo(12)
            assertThat(minCartItems(looseSize, product, requiredCustomizationMinOrderQuantity = null)).isEqualTo(12)
            assertThat(minCartItems(prePack, product, requiredCustomizationMinOrderQuantity = null)).isEqualTo(1)
        }
    }

    @Test
    fun `ignores a non-positive per-style minimum order quantity`() {
        val product = LayoutProduct(perStyleMinOrderQuantity = 0)

        assertThat(RetailerAssistantOrderMinimums.perStyleMinOrderQuantity(product)).isNull()
    }

    @Test
    fun `open sizing needs the per-style minimum and ignores required customization minimums like the cart`() {
        val option = ProductOption(minOrderQuantity = 50)
        val product = LayoutProduct(perStyleMinOrderQuantity = 12)

        assertThat(minCartItems(option, product, requiredCustomizationMinOrderQuantity = 20)).isEqualTo(12)
        assertThat(minCartItems(option, product, requiredCustomizationMinOrderQuantity = 4)).isEqualTo(12)
        assertThat(minCartItems(option, product)).isEqualTo(12)
    }

    @Test
    fun `a required customization minimum replaces the option minimum order quantity`() {
        val option = ProductOption(minOrderQuantity = 10)
        val product = LayoutProduct()

        assertThat(minCartItems(option, product, requiredCustomizationMinOrderQuantity = 5)).isEqualTo(5)
    }

    @Test
    fun `the option minimum order quantity falls back to the product minimum and then one`() {
        val option = ProductOption()
        val product = LayoutProduct(minOrderQuantity = 4)

        assertThat(minCartItems(option, product)).isEqualTo(4)
        assertThat(minCartItems(option, product.copy(minOrderQuantity = null))).isEqualTo(1)
    }

    @Test
    fun `rounds the minimum up to a multiple of the unit multiplier`() {
        val product = LayoutProduct()

        assertThat(minCartItems(ProductOption(minOrderQuantity = 5, unitMultiplier = 6), product)).isEqualTo(6)
        assertThat(minCartItems(ProductOption(minOrderQuantity = 7, unitMultiplier = 6), product)).isEqualTo(12)
        assertThat(minCartItems(ProductOption(minOrderQuantity = 12, unitMultiplier = 6), product)).isEqualTo(12)
    }

    @Test
    fun `treats a non-positive unit multiplier as one`() {
        val option = ProductOption(minOrderQuantity = 5, unitMultiplier = 0)

        assertThat(minCartItems(option, LayoutProduct())).isEqualTo(5)
    }

    private fun minCartItems(
        option: ProductOption,
        product: LayoutProduct,
        requiredCustomizationMinOrderQuantity: Long? = null,
    ): Long {
        return RetailerAssistantOrderMinimums.minCartItems(option, product, requiredCustomizationMinOrderQuantity)
    }
}
