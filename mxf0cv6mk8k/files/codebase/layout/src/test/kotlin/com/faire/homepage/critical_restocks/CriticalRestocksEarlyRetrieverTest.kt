package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.THRESHOLDS
import com.faire.recommendations.data_providers.CrEarlyProduct
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksEarlyRetrieverTest {
    private val brandA = Token.generate<BRAND>()
    private val brandB = Token.generate<BRAND>()

    @Test
    fun `products keep their brand and due_final`() {
        val products = CriticalRestocksTestData.products(2)
        val early = mapOf(
            products[0] to CrEarlyProduct(brandA, 0.06),
            products[1] to CrEarlyProduct(brandA, 0.05),
        )

        assertThat(CriticalRestocksEarlyRetriever.retrieve(early, THRESHOLDS))
            .isEqualTo(early)
    }

    @Test
    fun `a brand is kept when any of its products reaches the brand due floor`() {
        val products = CriticalRestocksTestData.products(2)
        val early = mapOf(
            products[0] to CrEarlyProduct(brandA, THRESHOLDS.brandDueFloor),
            products[1] to CrEarlyProduct(brandA, 0.001),
        )

        assertThat(CriticalRestocksEarlyRetriever.retrieve(early, THRESHOLDS).keys)
            .containsExactlyInAnyOrderElementsOf(products)
    }

    @Test
    fun `a brand is dropped when none of its products reaches the brand due floor`() {
        val products = CriticalRestocksTestData.products(2)
        val early = mapOf(
            products[0] to CrEarlyProduct(brandA, 0.05),
            products[1] to CrEarlyProduct(brandB, THRESHOLDS.brandDueFloor - 0.001),
        )

        assertThat(CriticalRestocksEarlyRetriever.retrieve(early, THRESHOLDS).keys).containsExactly(products[0])
    }

    @Test
    fun `a raised brand due floor in config drops more brands`() {
        val product = CriticalRestocksTestData.products(1).single()
        val early = mapOf(product to CrEarlyProduct(brandA, 0.05))

        assertThat(CriticalRestocksEarlyRetriever.retrieve(early, THRESHOLDS.copy(brandDueFloor = 0.06))).isEmpty()
    }

    @Test
    fun `only the highest due_final products are kept up to the max, ties broken by token`() {
        val products = CriticalRestocksTestData.products(5)
        val early = products.mapIndexed { index, product ->
            product to CrEarlyProduct(brandA, 0.1 + index * 0.01)
        }.toMap()

        val retrieved = CriticalRestocksEarlyRetriever.retrieve(early, THRESHOLDS, maxCandidates = 3)

        assertThat(retrieved.keys).isEqualTo(products.takeLast(3).toSet())
    }

    @Test
    fun `equal due_final products are cut by product token`() {
        val products = CriticalRestocksTestData.products(4)
        val early = products.associateWith { CrEarlyProduct(brandA, 0.05) }

        val retrieved = CriticalRestocksEarlyRetriever.retrieve(early, THRESHOLDS, maxCandidates = 2)

        assertThat(retrieved.keys).isEqualTo(products.sortedBy { it.id }.take(2).toSet())
    }

    @Test
    fun `a max above the product count keeps every product`() {
        val products = CriticalRestocksTestData.products(3)
        val early = products.associateWith { CrEarlyProduct(brandA, 0.05) }

        assertThat(CriticalRestocksEarlyRetriever.retrieve(early, THRESHOLDS, maxCandidates = 10).keys)
            .isEqualTo(products.toSet())
    }

    @Test
    fun `products dropped by the brand floor do not use up the max`() {
        val products = CriticalRestocksTestData.products(4)
        val early = mapOf(
            products[0] to CrEarlyProduct(brandB, THRESHOLDS.brandDueFloor - 0.001),
            products[1] to CrEarlyProduct(brandB, THRESHOLDS.brandDueFloor - 0.002),
            products[2] to CrEarlyProduct(brandA, 0.05),
            products[3] to CrEarlyProduct(brandA, 0.06),
        )

        val retrieved = CriticalRestocksEarlyRetriever.retrieve(early, THRESHOLDS, maxCandidates = 2)

        assertThat(retrieved.keys).isEqualTo(setOf(products[2], products[3]))
    }

    @Test
    fun `no early products retrieve nothing`() {
        assertThat(CriticalRestocksEarlyRetriever.retrieve(mapOf(), THRESHOLDS)).isEmpty()
    }
}
