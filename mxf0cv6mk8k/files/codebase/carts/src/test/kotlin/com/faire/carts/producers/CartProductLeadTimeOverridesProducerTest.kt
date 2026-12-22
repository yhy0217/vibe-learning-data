package com.faire.carts.producers

import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductLeadTimeLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.LeadTimeBounds
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartProductLeadTimeOverridesProducerTest {
    private val brand = Token.generate<BRAND>()
    private val productWithOverride = Token.generate<PRODUCT>()
    private val productWithoutOverride = Token.generate<PRODUCT>()
    private val override = LeadTimeBounds(lowerBoundLeadTimeDays = 5L, upperBoundLeadTimeDays = 12L)

    private val leadTimeLoader = mockk<CartProductLeadTimeLoader>()
    private val producer = CartProductLeadTimeOverridesProducer(leadTimeLoader)

    @Test
    fun `loads overrides for every product in the cart`() {
        every {
            leadTimeLoader.loadProductLeadTimeOverrides(setOf(productWithOverride, productWithoutOverride))
        } returns mapOf(productWithOverride to override)

        val cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval> = mapOf(
            productWithOverride to CartProductForCartRetrievalFixture.create(token = productWithOverride, brandToken = brand),
            productWithoutOverride to CartProductForCartRetrievalFixture.create(token = productWithoutOverride, brandToken = brand),
        )

        val result = producer.produces(cartProducts)

        assertThat(result).containsExactly(entry(productWithOverride, override))
    }

    @Test
    fun `returns no overrides when no product has one`() {
        every { leadTimeLoader.loadProductLeadTimeOverrides(setOf(productWithoutOverride)) } returns mapOf()

        val cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval> = mapOf(
            productWithoutOverride to CartProductForCartRetrievalFixture.create(token = productWithoutOverride, brandToken = brand),
        )

        val result = producer.produces(cartProducts)

        assertThat(result).isEmpty()
    }
}
