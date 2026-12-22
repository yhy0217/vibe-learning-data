package com.faire.layout.recommendations

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class BrandDiversityReordererTest {
    private val brandA = "b_brandA".toToken<BRAND>()
    private val brandB = "b_brandB".toToken<BRAND>()
    private val brandC = "b_brandC".toToken<BRAND>()

    @Test
    fun `takes the top product from each brand before the next product from each brand`() {
        val a1 = "p_a1".toToken<PRODUCT>()
        val a2 = "p_a2".toToken<PRODUCT>()
        val b1 = "p_b1".toToken<PRODUCT>()
        val b2 = "p_b2".toToken<PRODUCT>()
        val c1 = "p_c1".toToken<PRODUCT>()

        val reordered = BrandDiversityReorderer.reorder(
            rankedProductTokens = listOf(a1, a2, b1, b2, c1),
            brandByProductToken = mapOf(a1 to brandA, a2 to brandA, b1 to brandB, b2 to brandB, c1 to brandC),
        )

        assertThat(reordered).containsExactly(a1, b1, c1, a2, b2)
    }

    @Test
    fun `preserves brand ordering by first appearance and rank order within a brand`() {
        val b1 = "p_b1".toToken<PRODUCT>()
        val a1 = "p_a1".toToken<PRODUCT>()
        val a2 = "p_a2".toToken<PRODUCT>()
        val a3 = "p_a3".toToken<PRODUCT>()

        val reordered = BrandDiversityReorderer.reorder(
            rankedProductTokens = listOf(b1, a1, a2, a3),
            brandByProductToken = mapOf(b1 to brandB, a1 to brandA, a2 to brandA, a3 to brandA),
        )

        assertThat(reordered).containsExactly(b1, a1, a2, a3)
    }

    @Test
    fun `keeps products with unknown brand in their original position as singleton groups`() {
        val a1 = "p_a1".toToken<PRODUCT>()
        val a2 = "p_a2".toToken<PRODUCT>()
        val unknown = "p_unknown".toToken<PRODUCT>()

        val reordered = BrandDiversityReorderer.reorder(
            rankedProductTokens = listOf(a1, a2, unknown),
            brandByProductToken = mapOf(a1 to brandA, a2 to brandA),
        )

        assertThat(reordered).containsExactly(a1, unknown, a2)
    }

    @Test
    fun `returns the input unchanged when there is at most one product`() {
        val a1 = "p_a1".toToken<PRODUCT>()

        assertThat(BrandDiversityReorderer.reorder(listOf(), mapOf())).isEmpty()
        assertThat(BrandDiversityReorderer.reorder(listOf(a1), mapOf(a1 to brandA))).containsExactly(a1)
    }
}
