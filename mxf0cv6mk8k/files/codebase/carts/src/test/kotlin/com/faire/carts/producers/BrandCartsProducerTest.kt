package com.faire.carts.producers

import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.carts.PaginatedBrandCartsDataFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class BrandCartsProducerTest {
    private val producer = BrandCartsProducer()

    @Test
    fun `producer returns brand carts with 2 items each for 2 brands`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()

        val paginatedData = PaginatedBrandCartsDataFixture.create(
            brandTokens = listOf(brandToken1, brandToken2),
            savedForLater = false,
        )

        val cartItem1Brand1 = CartItemWithoutProductFieldsFixture.create(
            brandToken = brandToken1,
            quantity = 2L,
        ).cartItem!!

        val cartItem2Brand1 = CartItemWithoutProductFieldsFixture.create(
            brandToken = brandToken1,
            quantity = 3L,
        ).cartItem!!

        val cartItem1Brand2 = CartItemWithoutProductFieldsFixture.create(
            brandToken = brandToken2,
            quantity = 1L,
        ).cartItem!!

        val cartItem2Brand2 = CartItemWithoutProductFieldsFixture.create(
            brandToken = brandToken2,
            quantity = 4L,
        ).cartItem!!

        val cartItems = listOf(cartItem1Brand1, cartItem2Brand1, cartItem1Brand2, cartItem2Brand2)

        val result = producer.produce(paginatedData, cartItems, includeEmptyBrandCarts = false)

        assertThat(result).hasSize(2)

        val brandCart1 = result.firstOrNull { it.brandToken == brandToken1.id }
        assertThat(brandCart1!!.items).containsExactlyInAnyOrder(cartItem1Brand1, cartItem2Brand1)

        val brandCart2 = result.firstOrNull { it.brandToken == brandToken2.id }
        assertThat(brandCart2!!.items).containsExactlyInAnyOrder(cartItem1Brand2, cartItem2Brand2)
    }

    @Test
    fun `producer returns empty list when paginatedBrandCartsData brandCarts is empty`() {
        val paginatedData = PaginatedBrandCartsDataFixture.create(
            brandTokens = listOf(),
            savedForLater = false,
        )

        val brandToken = Token.generate<BRAND>()
        val cartItem = CartItemWithoutProductFieldsFixture.create(
            brandToken = brandToken,
            quantity = 2L,
        ).cartItem!!
        val cartItems = listOf(cartItem)

        val result = producer.produce(paginatedData, cartItems, includeEmptyBrandCarts = false)

        assertThat(result).isEmpty()
    }

    @Test
    fun `brand carts without items are filtered out when includeEmptyBrandCarts is false`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()

        val paginatedData = PaginatedBrandCartsDataFixture.create(
            brandTokens = listOf(brandToken1, brandToken2),
            savedForLater = false,
        )

        val result = producer.produce(paginatedData, listOf(), includeEmptyBrandCarts = false)

        assertThat(result).isEmpty()
    }

    @Test
    fun `brand carts without items are included when includeEmptyBrandCarts is true`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()

        val paginatedData = PaginatedBrandCartsDataFixture.create(
            brandTokens = listOf(brandToken1, brandToken2),
            savedForLater = false,
        )

        val result = producer.produce(paginatedData, listOf(), includeEmptyBrandCarts = true)

        assertThat(result).hasSize(2)
        assertThat(result.map { it.brandToken }).containsExactlyInAnyOrder(brandToken1.id, brandToken2.id)
        assertThat(result).allMatch { it.items.isEmpty() }
    }
}
