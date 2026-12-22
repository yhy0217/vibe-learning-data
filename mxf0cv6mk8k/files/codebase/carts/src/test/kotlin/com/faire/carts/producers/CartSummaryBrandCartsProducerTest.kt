package com.faire.carts.producers

import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.carts.PaginatedBrandCartsDataFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItemWithoutProductFields
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartSummaryBrandCartsProducerTest {
    private val producer = CartSummaryBrandCartsProducer()

    @Test
    fun `attaches each brand's cart items to its brand cart in brand cart order`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brand1Item = CartItemWithoutProductFieldsFixture.create(brandToken = brandToken1)
        val brand2Item = CartItemWithoutProductFieldsFixture.create(brandToken = brandToken2)

        val result = produce(
            brandTokens = listOf(brandToken1, brandToken2),
            positiveQuantityCartItems = listOf(brand2Item, brand1Item),
            cartItems = listOf(brand2Item, brand1Item),
        )

        assertThat(result.map { it.brandToken }).containsExactly(brandToken1.id, brandToken2.id)
        assertThat(result[0].items).containsExactly(brand1Item.cartItem)
        assertThat(result[1].items).containsExactly(brand2Item.cartItem)
    }

    @Test
    fun `brand cart with no positive-quantity items is dropped`() {
        val emptyBrandToken = Token.generate<BRAND>()
        val brandTokenWithItem = Token.generate<BRAND>()
        val cartItem = CartItemWithoutProductFieldsFixture.create(brandToken = brandTokenWithItem)

        val result = produce(
            brandTokens = listOf(emptyBrandToken, brandTokenWithItem),
            positiveQuantityCartItems = listOf(cartItem),
            cartItems = listOf(cartItem),
        )

        assertThat(result.map { it.brandToken }).containsExactly(brandTokenWithItem.id)
    }

    @Test
    fun `brand cart whose positive-quantity items were all filtered out surfaces with no items`() {
        val brandToken = Token.generate<BRAND>()
        val savedForLaterItem = CartItemWithoutProductFieldsFixture.create(brandToken = brandToken, savedForLater = true)

        val result = produce(
            brandTokens = listOf(brandToken),
            positiveQuantityCartItems = listOf(savedForLaterItem),
        )

        assertThat(result).hasSize(1)
        assertThat(result.single().items).isEmpty()
    }

    private fun produce(
        brandTokens: List<Token<BRAND>>,
        positiveQuantityCartItems: List<CartItemWithoutProductFields> = listOf(),
        cartItems: List<CartItemWithoutProductFields> = listOf(),
    ): List<BrandCart> = producer.produces(
        paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(brandTokens = brandTokens),
        cartItemsWithoutProductFields = positiveQuantityCartItems,
        cartItems = cartItems.map { it.cartItem!! },
    )
}
