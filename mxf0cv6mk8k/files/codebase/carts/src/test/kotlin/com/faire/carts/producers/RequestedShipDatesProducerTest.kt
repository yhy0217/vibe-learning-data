package com.faire.carts.producers

import com.faire.carts.PaginatedBrandCartsDataFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.test.asserts.containsExactly
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class RequestedShipDatesProducerTest {
    private val producer = RequestedShipDatesProducer()

    @Test
    fun `produces returns empty map when no brand carts exist`() {
        val paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(brandTokens = listOf())

        assertThat(producer.produces(paginatedBrandCartsData)).isEmpty()
    }

    @Test
    fun `produces returns empty map when brand carts have no requested ship dates`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(
            brandTokens = listOf(brandToken1, brandToken2),
            includeRequestedShipDates = false,
        )

        assertThat(producer.produces(paginatedBrandCartsData)).isEmpty()
    }

    @Test
    fun `produces returns map with single entry when one brand cart has requested ship date`() {
        val brandToken = Token.generate<BRAND>()
        val paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(
            brandTokens = listOf(brandToken),
            includeRequestedShipDates = true,
        )

        val result = producer.produces(paginatedBrandCartsData)

        assertThat(result).containsExactly(brandToken.id to 1700000000000L) // Base time from fixture
    }

    @Test
    fun `produces returns map with multiple entries when multiple brand carts have requested ship dates`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(
            brandTokens = listOf(brandToken1, brandToken2),
            includeRequestedShipDates = true,
        )

        assertThat(producer.produces(paginatedBrandCartsData)).containsExactly(
            brandToken1.id to 1700000000000L, // Base time for index 0
            brandToken2.id to 1700000060000L, // Base time + 1000 for index 1
        )
    }
}
