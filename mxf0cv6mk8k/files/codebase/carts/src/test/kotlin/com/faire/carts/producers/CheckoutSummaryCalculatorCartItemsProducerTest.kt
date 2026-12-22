package com.faire.carts.producers

import com.faire.carts.CartItemFixture
import com.faire.carts.PaginatedBrandCartsDataFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutSummaryCalculatorCartItemsProducerTest {
    private val producer = CheckoutSummaryCalculatorCartItemsProducer()

    @Test
    fun `uses brand cart order and keeps item order within each brand`() {
        val firstBrand = Token.generate<BRAND>()
        val secondBrand = Token.generate<BRAND>()
        val firstItem = CartItemFixture.create(brandToken = firstBrand)
        val anotherFirstBrandItem = CartItemFixture.create(brandToken = firstBrand)
        val secondBrandItem = CartItemFixture.create(brandToken = secondBrand)
        val brandCarts = PaginatedBrandCartsDataFixture.create(brandTokens = listOf(firstBrand, secondBrand))

        val orderedItems = producer.produce(brandCarts, listOf(secondBrandItem, firstItem, anotherFirstBrandItem))

        assertThat(orderedItems).containsExactly(firstItem, anotherFirstBrandItem, secondBrandItem)
    }

    @Test
    fun `skips brand carts without eligible items`() {
        val brandWithoutEligibleItems = Token.generate<BRAND>()
        val brandWithEligibleItems = Token.generate<BRAND>()
        val eligibleItem = CartItemFixture.create(brandToken = brandWithEligibleItems)
        val brandCarts = PaginatedBrandCartsDataFixture.create(
            brandTokens = listOf(brandWithoutEligibleItems, brandWithEligibleItems),
        )

        val orderedItems = producer.produce(brandCarts, listOf(eligibleItem))

        assertThat(orderedItems).containsExactly(eligibleItem)
    }
}
