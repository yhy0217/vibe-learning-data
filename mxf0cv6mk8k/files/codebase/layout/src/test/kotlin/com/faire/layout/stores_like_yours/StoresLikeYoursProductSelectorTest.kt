package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.badges.LayoutPreviouslyOrderedProductsFetcher
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val MIN = StoresLikeYoursHubProductCarouselBuilder.MIN_PRODUCTS
private const val MAX = StoresLikeYoursHubProductCarouselBuilder.MAX_PRODUCTS

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class StoresLikeYoursProductSelectorTest {
    private val retailerToken = Token.generate<RETAILER>()

    private val previouslyOrderedProductsFetcher = mockk<LayoutPreviouslyOrderedProductsFetcher> {
        every { getPreviouslyOrderedProductTokens(retailerToken, any()) } returns setOf()
    }
    private val selector = StoresLikeYoursProductSelector(previouslyOrderedProductsFetcher)

    @Test
    fun `keeps every list as it is when nothing repeats and nothing was ordered`() {
        val lists = mapOf("a" to tokens(MIN), "b" to tokens(MIN), "c" to tokens(MIN))

        assertThat(selector.select(retailerToken, lists)).isEqualTo(lists)
    }

    @Test
    fun `removes the products the retailer already ordered from every list`() {
        val a = tokens(MIN + 1)
        val b = tokens(MIN + 1)
        every { previouslyOrderedProductsFetcher.getPreviouslyOrderedProductTokens(retailerToken, any()) } returns
            setOf(a[0], b[1])

        val selected = selector.select(retailerToken, mapOf("a" to a, "b" to b))

        assertThat(selected).isEqualTo(mapOf("a" to a.drop(1), "b" to b - b[1]))
    }

    @Test
    fun `keeps a product offered by several lists only in the first of them`() {
        val a = tokens(MIN)
        val b = tokens(MIN)
        val c = tokens(MIN)

        val selected = selector.select(retailerToken, mapOf("a" to a, "b" to listOf(a[0]) + b, "c" to b + c))

        assertThat(selected).isEqualTo(mapOf("a" to a, "b" to b, "c" to c))
    }

    @Test
    fun `keeps a product repeated within one list once`() {
        val products = tokens(MIN)

        assertThat(selector.selectNotOrdered(retailerToken, products + products)).isEqualTo(products)
    }

    @Test
    fun `keeps a list to the products it reserves and leaves the rest to the later lists`() {
        val a = tokens(MAX * 3)
        val reserved = a.take(MAX * 2)

        val selected = selector.select(retailerToken, mapOf("a" to a, "b" to a.takeLast(MIN) + reserved.take(MIN)))

        assertThat(selected.getValue("a")).isEqualTo(reserved)
        assertThat(selected.getValue("b")).isEqualTo(a.takeLast(MIN))
    }

    @Test
    fun `takes no products from the later lists for a list with too few products to show`() {
        val a = tokens(MIN - 1)
        val b = a + tokens(MIN)

        val selected = selector.select(retailerToken, mapOf("a" to a, "b" to b))

        assertThat(selected).isEqualTo(mapOf("a" to a, "b" to b))
    }

    @Test
    fun `deduplicates without the ordered filter when the orders cannot be read`() {
        val a = tokens(MIN)
        val b = tokens(MIN)
        every { previouslyOrderedProductsFetcher.getPreviouslyOrderedProductTokens(retailerToken, any()) } throws
            IllegalStateException("replica is down")

        assertThat(selector.select(retailerToken, mapOf("a" to a, "b" to a + b))).isEqualTo(mapOf("a" to a, "b" to b))
        assertThat(selector.selectNotOrdered(retailerToken, a + a)).isEqualTo(a)
    }

    @Test
    fun `looks up the ordered products of all the lists in one read`() {
        val a = tokens(2)
        val b = tokens(2)

        selector.select(retailerToken, mapOf("a" to a, "b" to listOf(a[1]) + b))

        verify(exactly = 1) {
            previouslyOrderedProductsFetcher.getPreviouslyOrderedProductTokens(retailerToken, (a + b).toSet())
        }
    }

    private fun tokens(count: Int): List<Token<PRODUCT>> = List(count) { Token.generate<PRODUCT>() }
}
