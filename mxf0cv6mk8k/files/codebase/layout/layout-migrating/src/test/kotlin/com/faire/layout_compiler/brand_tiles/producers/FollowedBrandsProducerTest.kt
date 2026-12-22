package com.faire.layout_compiler.brand_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.search.brands.FollowedBrandsFetcher
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_TILE)
internal class FollowedBrandsProducerTest {
    private val followedBrandsFetcher = mockk<FollowedBrandsFetcher>()
    private val producer = FollowedBrandsProducer(followedBrandsFetcher)

    @Test
    fun `returns the retailer's followed brands`() {
        val retailerToken = Token.generate<RETAILER>()
        val followedBrandToken = Token.generate<BRAND>()
        every { followedBrandsFetcher.getBrandTokens(retailerToken) } returns setOf(followedBrandToken)

        val result = producer.produces(sessionDataFor(retailerToken))

        assertThat(result).containsExactly(followedBrandToken)
    }

    @Test
    fun `returns no followed brands for a logged out session`() {
        val result = producer.produces(sessionDataFor(retailerToken = null))

        assertThat(result).isEmpty()
    }

    private fun sessionDataFor(retailerToken: Token<RETAILER>?): SessionData = mockk {
        every { this@mockk.retailerToken } returns retailerToken
    }
}
