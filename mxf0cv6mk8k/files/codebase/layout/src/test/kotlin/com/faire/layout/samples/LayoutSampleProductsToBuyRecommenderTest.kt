package com.faire.layout.samples

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.persistence.TaxonomyQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SAMPLES)
internal class LayoutSampleProductsToBuyRecommenderTest {
    private val transactor = mockk<Transactor>()
    private val clock = mockk<Clock>()
    private val session = mockk<ReadSession>(relaxed = true)

    private lateinit var recommender: LayoutSampleProductsToBuyRecommender

    private val retailerToken = Token.generate<RETAILER>()
    private val productToken1 = Token.generate<PRODUCT>()

    @BeforeEach
    fun setUp() {
        recommender = LayoutSampleProductsToBuyRecommender(
            transactor = transactor,
            clock = clock,
        )
        mockkObject(TaxonomyQueries)
        every { transactor.callReplicaReadOnly<Any>(any()) } answers {
            val block = firstArg<(ReadSession) -> Any>()
            block(session)
        }
        every { clock.currentDateTime() } returns DateTime(2026, 3, 10, 0, 0)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(TaxonomyQueries)
    }

    @Test
    fun `suggestProductsToBuy returns null when session returns no sample requests`() {
        // relaxed session returns empty list by default for Yawn queries
        val result = recommender.suggestProductsToBuy(
            retailerToken = retailerToken,
            maxProducts = 25,
            minProducts = 1,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `filterProductsFromOrderedBrands returns null when fewer than minProducts remain after filtering`() {
        // Session returns empty list of products, so 0 < minProducts
        val result = recommender.filterProductsFromOrderedBrands(
            retailerToken = retailerToken,
            productTokens = listOf(productToken1),
            maxProducts = 25,
            minProducts = 1,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `filterProductsFromOrderedBrands returns empty list when minProducts is 0 and no products found`() {
        val result = recommender.filterProductsFromOrderedBrands(
            retailerToken = retailerToken,
            productTokens = listOf(),
            maxProducts = 25,
            minProducts = 0,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `suggestProductsToBuy returns empty list when minProducts is 0 and no products found`() {
        val result = recommender.suggestProductsToBuy(
            retailerToken = retailerToken,
            maxProducts = 25,
            minProducts = 0,
        )

        // relaxed session returns empty product list, 0 >= 0 minProducts, so returns empty list not null
        assertThat(result).isNotNull()
        assertThat(result).isEmpty()
    }
}
