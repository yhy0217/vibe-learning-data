package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.CartItemV2
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class PartitionedCartItemsV2ProducerTest {
    private val producer = PartitionedCartItemsV2Producer()

    private val requestIncludingOnlySelected: ValidatedGetCartRequest = mockk {
        every { includeOnlySelectedItems } returns true
    }

    @Test
    fun `includeOnlySelectedItems drops an unselected item and keeps a selected one`() {
        val unselectedToken = Token.generate<CART_ITEM>()
        val selectedToken = Token.generate<CART_ITEM>()

        val result = producer.produces(
            cartItemsV2 = listOf(
                CartItemV2(token = unselectedToken.id, selected = false),
                CartItemV2(token = selectedToken.id, selected = true),
            ),
            partition = CartItemPartition(
                activeTokens = setOf(unselectedToken, selectedToken),
                savedForLaterTokens = setOf(),
                removedTokens = setOf(),
            ),
            validatedGetCartRequest = requestIncludingOnlySelected,
        )

        assertThat(result.active.keys).containsExactly(selectedToken)
    }

    @Test
    fun `includeOnlySelectedItems does not filter out savedForLater items`() {
        // `selected` isn't displayed or updated in the UI on SFL or removed items. When an item is SFL, it keeps
        // its previous `selected` state.
        val token = Token.generate<CART_ITEM>()

        val result = producer.produces(
            cartItemsV2 = listOf(CartItemV2(token = token.id, selected = false)),
            partition = CartItemPartition(
                activeTokens = setOf(),
                savedForLaterTokens = setOf(token),
                removedTokens = setOf(),
            ),
            validatedGetCartRequest = requestIncludingOnlySelected,
        )

        assertThat(result.savedForLater.keys).containsExactly(token)
        assertThat(result.active).isEmpty()
    }

    @Test
    fun `includeOnlySelectedItems does not filter out removed items`() {
        // `selected` isn't displayed or updated in the UI on SFL or removed items. When an item is removed, it
        // keeps its previous `selected` state.
        val token = Token.generate<CART_ITEM>()

        val result = producer.produces(
            cartItemsV2 = listOf(CartItemV2(token = token.id, selected = false)),
            partition = CartItemPartition(
                activeTokens = setOf(),
                savedForLaterTokens = setOf(),
                removedTokens = setOf(token),
            ),
            validatedGetCartRequest = requestIncludingOnlySelected,
        )

        assertThat(result.removed.keys).containsExactly(token)
        assertThat(result.active).isEmpty()
    }

    @Test
    fun `includeOnlySelectedItems keeps a selected open-sizing tile that spans multiple rows`() {
        val token = Token.generate<CART_ITEM>()
        val siblingToken = Token.generate<CART_ITEM>()
        val tile = openSizingItem(token = token, associatedTokens = listOf(siblingToken)).copy(selected = true)

        val result = producer.produces(
            cartItemsV2 = listOf(tile),
            partition = CartItemPartition(
                activeTokens = setOf(token, siblingToken),
                savedForLaterTokens = setOf(),
                removedTokens = setOf(),
            ),
            validatedGetCartRequest = requestIncludingOnlySelected,
        )

        assertThat(result.active.keys).containsExactly(token)
    }

    private fun openSizingItem(token: Token<CART_ITEM>, associatedTokens: List<Token<CART_ITEM>>): CartItemV2 {
        return CartItemV2(
            token = token.id,
            type = CartItemV2.Type.OPEN_SIZING,
            associatedCartItemTokens = associatedTokens.map { it.id },
        )
    }
}
