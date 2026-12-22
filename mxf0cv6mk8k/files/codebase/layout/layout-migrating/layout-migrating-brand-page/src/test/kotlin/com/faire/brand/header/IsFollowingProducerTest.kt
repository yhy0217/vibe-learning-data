package com.faire.brand.header

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.search.brands.FollowedBrandsFetcher
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class IsFollowingProducerTest {
    private val followedBrandsFetcher: FollowedBrandsFetcher = mockk()
    private val producer = IsFollowingProducer(followedBrandsFetcher = followedBrandsFetcher)

    private val brandToken: Token<BRAND> = Token.generate()
    private val retailerToken: Token<RETAILER> = Token.generate()

    @Test
    fun `returns false without querying follows for a logged-out viewer`() {
        assertThat(producer.produce(FakeLoggedOutSessionData, brandToken)).isFalse()
    }

    @Test
    fun `returns false without querying follows for a brand user`() {
        val sessionData = FakeBrandSessionData(brandToken = brandToken)

        assertThat(producer.produce(sessionData, brandToken)).isFalse()
    }

    @Test
    fun `returns true when the retailer follows the brand`() {
        every { followedBrandsFetcher.getBrandTokens(retailerToken) } returns setOf(Token.generate(), brandToken)

        assertThat(producer.produce(FakeRetailerSessionData(retailerToken), brandToken)).isTrue()
    }

    @Test
    fun `returns false when the retailer only follows other brands`() {
        every { followedBrandsFetcher.getBrandTokens(retailerToken) } returns setOf(Token.generate())

        assertThat(producer.produce(FakeRetailerSessionData(retailerToken), brandToken)).isFalse()
    }

    @Test
    fun `returns false when the retailer follows no brands`() {
        every { followedBrandsFetcher.getBrandTokens(retailerToken) } returns setOf()

        assertThat(producer.produce(FakeRetailerSessionData(retailerToken), brandToken)).isFalse()
    }
}
