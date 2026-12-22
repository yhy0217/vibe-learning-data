package com.faire.layout.cart

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.cart.CartAnchorSelector.orderAnchors
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class CartAnchorSelectorTest {
    private val candles = Token.generate<TAXONOMY_TYPE>()
    private val mugs = Token.generate<TAXONOMY_TYPE>()

    @Test
    fun `all one taxonomy type - keeps the caller's order`() {
        val products = List(5) { Token.generate<PRODUCT>() }

        val ordered = orderAnchors(products, products.associateWith { candles })

        assertThat(ordered).isEqualTo(products)
    }

    @Test
    fun `no taxonomy type resolves - still returns every product in the caller's order`() {
        val products = List(5) { Token.generate<PRODUCT>() }

        val ordered = orderAnchors(products, mapOf())

        assertThat(ordered).isEqualTo(products)
    }

    @Test
    fun `interleaves types so the first anchors span the cart`() {
        val (candle1, candle2, candle3) = List(3) { Token.generate<PRODUCT>() }
        val mug1 = Token.generate<PRODUCT>()
        val products = listOf(candle1, candle2, candle3, mug1)
        val taxonomyTypes = mapOf(
            candle1 to candles,
            candle2 to candles,
            candle3 to candles,
            mug1 to mugs,
        )

        val ordered = orderAnchors(products, taxonomyTypes)

        assertThat(ordered).containsExactly(candle1, mug1, candle2, candle3)
    }

    @Test
    fun `prefers more recently added products within each taxonomy type`() {
        val (mug1, candle1, candle2, mug2) = List(4) { Token.generate<PRODUCT>() }
        val products = listOf(mug1, candle1, candle2, mug2)
        val taxonomyTypes = mapOf(
            mug1 to mugs,
            mug2 to mugs,
            candle1 to candles,
            candle2 to candles,
        )

        val ordered = orderAnchors(products, taxonomyTypes)

        assertThat(ordered).containsExactly(mug1, candle1, mug2, candle2)
    }

    @Test
    fun `products missing a taxonomy type are ordered after the types that resolved`() {
        val (unknown1, candle1, unknown2, candle2) = List(4) { Token.generate<PRODUCT>() }
        val products = listOf(unknown1, candle1, unknown2, candle2)

        val ordered = orderAnchors(products, mapOf(candle1 to candles, candle2 to candles))

        assertThat(ordered).containsExactly(candle1, unknown1, candle2, unknown2)
    }

    @Test
    fun `returns every product exactly once`() {
        val products = List(9) { Token.generate<PRODUCT>() }
        val taxonomyTypes = products
            .mapIndexed { index, token -> token to if (index % 2 == 0) candles else mugs }
            .toMap()

        val ordered = orderAnchors(products, taxonomyTypes)

        assertThat(ordered).containsExactlyInAnyOrderElementsOf(products)
    }

    @Test
    fun `empty cart returns nothing`() {
        assertThat(orderAnchors(listOf(), mapOf())).isEmpty()
    }
}
