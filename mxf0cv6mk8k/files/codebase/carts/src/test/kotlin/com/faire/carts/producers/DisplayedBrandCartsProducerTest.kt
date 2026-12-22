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
internal class DisplayedBrandCartsProducerTest {
    private val producer = DisplayedBrandCartsProducer()

    private fun requestIncludingOnlySelected(includeOnlySelectedItems: Boolean): ValidatedGetCartRequest {
        return mockk {
            every { this@mockk.includeOnlySelectedItems } returns includeOnlySelectedItems
        }
    }

    @Test
    fun `keeps only items in the active partition bucket`() {
        val activeToken = Token.generate<CART_ITEM>()
        val sflToken = Token.generate<CART_ITEM>()
        val removedToken = Token.generate<CART_ITEM>()
        val brandCart = BrandCartFixture.create(
            items = listOf(
                CartItemFixture.create(token = activeToken),
                CartItemFixture.create(token = sflToken),
                CartItemFixture.create(token = removedToken),
            ),
        )
        val partition = CartItemPartition(
            activeTokens = setOf(activeToken),
            savedForLaterTokens = setOf(sflToken),
            removedTokens = setOf(removedToken),
        )

        val result = producer.produces(listOf(brandCart), partition, requestIncludingOnlySelected(false))

        assertThat(result).hasSize(1)
        assertThat(result.first().items.map { it.token }).containsExactly(activeToken.id)
    }

    @Test
    fun `preserves brand cart with empty items when all items are excluded`() {
        val brandCart = BrandCartFixture.create(
            items = listOf(
                CartItemFixture.create(),
                CartItemFixture.create(),
            ),
        )
        val emptyPartition = CartItemPartition(
            activeTokens = setOf(),
            savedForLaterTokens = setOf(),
            removedTokens = setOf(),
        )

        val result = producer.produces(listOf(brandCart), emptyPartition, requestIncludingOnlySelected(false))

        assertThat(result).hasSize(1)
        assertThat(result.first().items).isEmpty()
        assertThat(result.first().brandToken).isEqualTo(brandCart.brandToken)
    }

    @Test
    fun `handles multiple brand carts independently`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val activeToken = Token.generate<CART_ITEM>()
        val sflToken = Token.generate<CART_ITEM>()

        val brandCart1 = BrandCartFixture.create(
            brandToken = brandToken1,
            items = listOf(CartItemFixture.create(token = sflToken)),
        )
        val brandCart2 = BrandCartFixture.create(
            brandToken = brandToken2,
            items = listOf(CartItemFixture.create(token = activeToken)),
        )
        val partition = CartItemPartition(
            activeTokens = setOf(activeToken),
            savedForLaterTokens = setOf(sflToken),
            removedTokens = setOf(),
        )

        val result = producer.produces(listOf(brandCart1, brandCart2), partition, requestIncludingOnlySelected(false))

        assertThat(result).hasSize(2)
        assertThat(result[0].brandToken).isEqualTo(brandToken1.id)
        assertThat(result[0].items).isEmpty()
        assertThat(result[1].brandToken).isEqualTo(brandToken2.id)
        assertThat(result[1].items.map { it.token }).containsExactly(activeToken.id)
    }

    @Test
    fun `drops unselected items only when the request excludes them from the item lists`() {
        val selectedToken = Token.generate<CART_ITEM>()
        val unselectedToken = Token.generate<CART_ITEM>()
        val brandCart = BrandCartFixture.create(
            items = listOf(
                CartItemFixture.create(token = selectedToken).copy(selected = true),
                CartItemFixture.create(token = unselectedToken).copy(selected = false),
            ),
        )
        val partition = CartItemPartition(
            activeTokens = setOf(selectedToken, unselectedToken),
            savedForLaterTokens = setOf(),
            removedTokens = setOf(),
        )

        val kept = producer.produces(listOf(brandCart), partition, requestIncludingOnlySelected(false))
        assertThat(kept.single().items.map { it.token })
            .containsExactlyInAnyOrder(selectedToken.id, unselectedToken.id)

        val excluded = producer.produces(listOf(brandCart), partition, requestIncludingOnlySelected(true))
        assertThat(excluded.single().items.map { it.token }).containsExactly(selectedToken.id)
    }

    @Test
    fun `treats an item with no selection set as selected`() {
        val legacyToken = Token.generate<CART_ITEM>()
        val brandCart = BrandCartFixture.create(
            items = listOf(CartItemFixture.create(token = legacyToken).copy(selected = null)),
        )
        val partition = CartItemPartition(
            activeTokens = setOf(legacyToken),
            savedForLaterTokens = setOf(),
            removedTokens = setOf(),
        )

        val result = producer.produces(listOf(brandCart), partition, requestIncludingOnlySelected(true))

        assertThat(result.single().items.map { it.token }).containsExactly(legacyToken.id)
    }

    @Test
    fun `returns empty list when input is empty`() {
        val partition = CartItemPartition(activeTokens = setOf(), savedForLaterTokens = setOf(), removedTokens = setOf())

        val result = producer.produces(listOf(), partition, requestIncludingOnlySelected(false))

        assertThat(result).isEmpty()
    }
}
