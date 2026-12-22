package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.UpdateCartRequestV2.BrandCartForUpdate
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartUpdateRequestItemsMergerTest {
    @Test
    fun `nested lines follow the top-level lines and take their brand cart's brand when they omit one`() {
        val brandToken = Token.generate<BRAND>().id
        val otherBrandToken = Token.generate<BRAND>().id
        val topLevelItem = CartItemForUpdate(productOptionToken = Token.generate<PRODUCT_OPTION>().id, quantity = 1)
        val nestedItemWithoutBrand = CartItemForUpdate(productOptionToken = Token.generate<PRODUCT_OPTION>().id, quantity = 2)
        val nestedItemWithBrand = CartItemForUpdate(
            productOptionToken = Token.generate<PRODUCT_OPTION>().id,
            brandToken = otherBrandToken,
            quantity = 3,
        )

        val merged = CartUpdateRequestItemsMerger.merge(
            cartItemsForUpdate = listOf(topLevelItem),
            brandCartsForUpdate = listOf(
                BrandCartForUpdate(brandToken = brandToken, items = listOf(nestedItemWithoutBrand, nestedItemWithBrand)),
            ),
        )

        assertThat(merged).containsExactly(
            topLevelItem,
            nestedItemWithoutBrand.copy(brandToken = brandToken),
            nestedItemWithBrand,
        )
    }

    @Test
    fun `brand carts without lines add nothing`() {
        val topLevelItem = CartItemForUpdate(productOptionToken = Token.generate<PRODUCT_OPTION>().id, quantity = 1)

        val merged = CartUpdateRequestItemsMerger.merge(
            cartItemsForUpdate = listOf(topLevelItem),
            brandCartsForUpdate = listOf(BrandCartForUpdate(brandToken = Token.generate<BRAND>().id, savedForLater = true)),
        )

        assertThat(merged).containsExactly(topLevelItem)
    }
}
