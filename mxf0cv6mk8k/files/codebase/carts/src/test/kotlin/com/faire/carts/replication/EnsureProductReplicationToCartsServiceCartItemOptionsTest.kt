package com.faire.carts.replication

import com.faire.carts.persistence.CartItemTokens
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class EnsureProductReplicationToCartsServiceCartItemOptionsTest {
    private val transactor = mockk<Transactor>()
    private val service = EnsureProductReplicationToCartsService(transactor)

    @Test
    fun `no cart item tokens means no lookup`() {
        assertThat(
            service.findProductOptionTokensForCartItemsInCart(
                cartToken = Token.generate(),
                cartItemTokens = listOf(),
            ),
        ).isEmpty()
    }

    @Test
    fun `the options of the found lines are returned, deduplicated`() {
        val sharedOptionToken = Token.generate<PRODUCT_OPTION>()
        val otherOptionToken = Token.generate<PRODUCT_OPTION>()
        stubLookup(
            cartItemTokens(sharedOptionToken),
            cartItemTokens(sharedOptionToken),
            cartItemTokens(otherOptionToken),
        )

        assertThat(
            service.findProductOptionTokensForCartItemsInCart(
                cartToken = Token.generate(),
                cartItemTokens = listOf(Token.generate(), Token.generate(), Token.generate()),
            ),
        ).containsExactlyInAnyOrder(sharedOptionToken, otherOptionToken)
    }

    @Test
    fun `a token that names no line of this cart contributes no option`() {
        stubLookup()

        assertThat(
            service.findProductOptionTokensForCartItemsInCart(
                cartToken = Token.generate(),
                cartItemTokens = listOf(Token.generate()),
            ),
        ).isEmpty()
    }

    private fun stubLookup(vararg storedLines: CartItemTokens) {
        every {
            transactor.callReplicaReadOnly<Map<Token<CART_ITEM>, CartItemTokens>>(any())
        } returns storedLines.associateBy { it.token }
    }

    private fun cartItemTokens(productOptionToken: Token<PRODUCT_OPTION>): CartItemTokens {
        return CartItemTokens(
            token = Token.generate(),
            productToken = Token.generate(),
            productOptionToken = productOptionToken,
            productCollectionToken = null,
            brandToken = Token.generate(),
        )
    }
}
