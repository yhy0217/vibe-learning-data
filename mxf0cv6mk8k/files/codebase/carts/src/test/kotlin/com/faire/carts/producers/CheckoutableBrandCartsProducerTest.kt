package com.faire.carts.producers

import com.faire.carts.BrandCartFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.ValidatedGetCartRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CheckoutableBrandCartsProducerTest {
    private val producer = CheckoutableBrandCartsProducer()

    private fun requestIncludingOnlySelectedInTotals(includeOnlySelectedItemsInTotals: Boolean): ValidatedGetCartRequest {
        return mockk {
            every { this@mockk.includeOnlySelectedItemsInTotals } returns includeOnlySelectedItemsInTotals
        }
    }

    @Test
    fun `keeps every displayed item when totals include unselected items`() {
        val selectedToken = Token.generate<CART_ITEM>()
        val unselectedToken = Token.generate<CART_ITEM>()
        val brandCart = BrandCartFixture.create(
            items = listOf(
                CartItemFixture.create(token = selectedToken).copy(selected = true),
                CartItemFixture.create(token = unselectedToken).copy(selected = false),
            ),
        )

        val result = producer.produces(listOf(brandCart), requestIncludingOnlySelectedInTotals(false))

        assertThat(result.single().items.map { it.token })
            .containsExactlyInAnyOrder(selectedToken.id, unselectedToken.id)
    }

    @Test
    fun `drops unselected items when totals include only selected items`() {
        val selectedToken = Token.generate<CART_ITEM>()
        val unselectedToken = Token.generate<CART_ITEM>()
        val legacyToken = Token.generate<CART_ITEM>()
        val brandCart = BrandCartFixture.create(
            items = listOf(
                CartItemFixture.create(token = selectedToken).copy(selected = true),
                CartItemFixture.create(token = unselectedToken).copy(selected = false),
                CartItemFixture.create(token = legacyToken).copy(selected = null),
            ),
        )

        val result = producer.produces(listOf(brandCart), requestIncludingOnlySelectedInTotals(true))

        assertThat(result.single().items.map { it.token })
            .containsExactlyInAnyOrder(selectedToken.id, legacyToken.id)
    }

    @Test
    fun `preserves a brand cart whose items are all unselected`() {
        val brandToken = Token.generate<BRAND>()
        val brandCart = BrandCartFixture.create(
            brandToken = brandToken,
            items = listOf(CartItemFixture.create().copy(selected = false)),
        )

        val result = producer.produces(listOf(brandCart), requestIncludingOnlySelectedInTotals(true))

        assertThat(result.single().brandToken).isEqualTo(brandToken.id)
        assertThat(result.single().items).isEmpty()
    }
}
